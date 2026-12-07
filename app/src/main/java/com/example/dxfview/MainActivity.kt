package com.example.dxfview

import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.Charset
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

data class Pt2D(val x: Float, val y: Float)

// DXF 单位仅保留 cm 与 inch（1 inch = 2.54 cm）
enum class LengthUnit(val label: String, val cmFactor: Float) {
    CM("cm", 1f),
    INCH("inch", 2.54f);

    fun next(): LengthUnit = when (this) {
        CM -> INCH
        INCH -> CM
    }
}

enum class DrawColorPreset(val label: String, val color: Color, val dxfColorIndex: Int) {
    RED("红", Color(0xFFEF4444), 1),
    YELLOW("黄", Color(0xFFFACC15), 2),
    GREEN("绿", Color(0xFF22C55E), 3);

    fun next(): DrawColorPreset = when (this) {
        RED -> YELLOW
        YELLOW -> GREEN
        GREEN -> RED
    }
}

data class ZipSourceEntry(
    val name: String,
    val rawBytes: ByteArray,
    val parsedAsText: Boolean,
    val lineSeparator: String = "\n"
)

data class ZipArchiveSession(
    val entries: List<ZipSourceEntry>,
    val parsedEntryCount: Int
)

sealed class DxfEntity {
    abstract val id: Int
    abstract val layer: String
    abstract val isInternal: Boolean
    abstract val colorArgb: Int?
    abstract val dxfColorIndex: Int?
    abstract val sourceZipEntry: String?

    data class LineEntity(
        override val id: Int,
        override val layer: String,
        val start: Pt2D,
        val end: Pt2D,
        override val isInternal: Boolean = false,
        override val colorArgb: Int? = null,
        override val dxfColorIndex: Int? = null,
        override val sourceZipEntry: String? = null
    ) : DxfEntity()

    data class PolylineEntity(
        override val id: Int,
        override val layer: String,
        val points: List<Pt2D>,
        val closed: Boolean,
        override val isInternal: Boolean = false,
        override val colorArgb: Int? = null,
        override val dxfColorIndex: Int? = null,
        val controlPoints: List<Pt2D> = emptyList(),
        val isSmoothArc: Boolean = false,
        val shadowControlPoints: List<Pt2D> = emptyList(),
        val shadowPoints: List<Pt2D> = emptyList(),
        val showShadow: Boolean = false,
        override val sourceZipEntry: String? = null
    ) : DxfEntity()

    data class CircleEntity(
        override val id: Int,
        override val layer: String,
        val center: Pt2D,
        val radius: Float,
        override val isInternal: Boolean = true,
        override val colorArgb: Int? = null,
        override val dxfColorIndex: Int? = null,
        override val sourceZipEntry: String? = null
    ) : DxfEntity()

    data class ArcEntity(
        override val id: Int,
        override val layer: String,
        val center: Pt2D,
        val radius: Float,
        val startAngleDeg: Float,
        val endAngleDeg: Float,
        override val isInternal: Boolean = false,
        override val colorArgb: Int? = null,
        override val dxfColorIndex: Int? = null,
        override val sourceZipEntry: String? = null
    ) : DxfEntity()

    data class TextEntity(
        override val id: Int,
        override val layer: String,
        val position: Pt2D,
        val text: String,
        val height: Float,
        val rotationDeg: Float,
        override val isInternal: Boolean = false,
        override val colorArgb: Int? = null,
        override val dxfColorIndex: Int? = null,
        override val sourceZipEntry: String? = null
    ) : DxfEntity()
}

data class DxfModel(
    val entities: List<DxfEntity>,
    val minX: Float,
    val minY: Float,
    val maxX: Float,
    val maxY: Float,
    val isBinaryDxf: Boolean = false
)

enum class CanvasTool {
    SELECT,
    MEASURE,
    DRAW_LINE,
    DRAW_ARC,
    EDIT_SHAPE
}

data class MeasuredSegmentRef(
    val entityId: Int,
    val segIndex: Int,
    val a: Pt2D,
    val b: Pt2D,
    val length: Float,
    val labelPrefix: String = "长度 "
)

private fun computeBounds(entities: List<DxfEntity>, includeTexts: Boolean = true): FloatArray {
    var minX = Float.POSITIVE_INFINITY
    var minY = Float.POSITIVE_INFINITY
    var maxX = Float.NEGATIVE_INFINITY
    var maxY = Float.NEGATIVE_INFINITY

    fun includePt(p: Pt2D) {
        if (p.x.isFinite() && p.y.isFinite()) {
            minX = min(minX, p.x)
            minY = min(minY, p.y)
            maxX = max(maxX, p.x)
            maxY = max(maxY, p.y)
        }
    }

    for (ent in entities) {
        when (ent) {
            is DxfEntity.LineEntity -> {
                includePt(ent.start)
                includePt(ent.end)
            }
            is DxfEntity.PolylineEntity -> {
                for (pt in ent.points) includePt(pt)
                for (cp in ent.controlPoints) includePt(cp)
            }
            is DxfEntity.CircleEntity -> {
                includePt(Pt2D(ent.center.x - ent.radius, ent.center.y - ent.radius))
                includePt(Pt2D(ent.center.x + ent.radius, ent.center.y + ent.radius))
            }
            is DxfEntity.ArcEntity -> {
                includePt(Pt2D(ent.center.x - ent.radius, ent.center.y - ent.radius))
                includePt(Pt2D(ent.center.x + ent.radius, ent.center.y + ent.radius))
            }
            is DxfEntity.TextEntity -> {
                if (includeTexts) includePt(ent.position)
            }
        }
    }

    if (!minX.isFinite()) {
        return floatArrayOf(0f, 0f, 100f, 100f)
    }
    return floatArrayOf(minX, minY, maxX, maxY)
}

private fun scaleModel(model: DxfModel, ratio: Float): DxfModel {
    if (abs(ratio - 1f) < 1e-6f) return model
    val scaledEntities = model.entities.map { ent ->
        when (ent) {
            is DxfEntity.LineEntity -> ent.copy(
                start = Pt2D(ent.start.x * ratio, ent.start.y * ratio),
                end = Pt2D(ent.end.x * ratio, ent.end.y * ratio)
            )
            is DxfEntity.PolylineEntity -> ent.copy(
                points = ent.points.map { Pt2D(it.x * ratio, it.y * ratio) },
                controlPoints = ent.controlPoints.map { Pt2D(it.x * ratio, it.y * ratio) },
                shadowPoints = ent.shadowPoints.map { Pt2D(it.x * ratio, it.y * ratio) },
                shadowControlPoints = ent.shadowControlPoints.map { Pt2D(it.x * ratio, it.y * ratio) }
            )
            is DxfEntity.CircleEntity -> ent.copy(
                center = Pt2D(ent.center.x * ratio, ent.center.y * ratio),
                radius = ent.radius * ratio
            )
            is DxfEntity.ArcEntity -> ent.copy(
                center = Pt2D(ent.center.x * ratio, ent.center.y * ratio),
                radius = ent.radius * ratio
            )
            is DxfEntity.TextEntity -> ent.copy(
                position = Pt2D(ent.position.x * ratio, ent.position.y * ratio),
                height = max(ent.height * ratio, 1f)
            )
        }
    }
    val b = computeBounds(scaledEntities)
    return model.copy(
        entities = scaledEntities,
        minX = b[0],
        minY = b[1],
        maxX = b[2],
        maxY = b[3]
    )
}

private fun sampleThreePointArc(
    pStart: Pt2D,
    pMid: Pt2D,
    pEnd: Pt2D,
    includeFirst: Boolean,
    steps: Int = 18
): List<Pt2D> {
    val x1 = pStart.x.toDouble()
    val y1 = pStart.y.toDouble()
    val x2 = pMid.x.toDouble()
    val y2 = pMid.y.toDouble()
    val x3 = pEnd.x.toDouble()
    val y3 = pEnd.y.toDouble()

    val d = 2.0 * (x1 * (y2 - y3) + x2 * (y3 - y1) + x3 * (y1 - y2))
    if (abs(d) < 1e-7) {
        val out = ArrayList<Pt2D>()
        if (includeFirst) out.add(pStart)
        out.add(pMid)
        out.add(pEnd)
        return out
    }

    val ux = ((x1 * x1 + y1 * y1) * (y2 - y3) + (x2 * x2 + y2 * y2) * (y3 - y1) + (x3 * x3 + y3 * y3) * (y1 - y2)) / d
    val uy = ((x1 * x1 + y1 * y1) * (x3 - x2) + (x2 * x2 + y2 * y2) * (x1 - x3) + (x3 * x3 + y3 * y3) * (x2 - x1)) / d
    val r = hypot(x1 - ux, y1 - uy)

    fun deg(x: Double, y: Double): Double {
        val a = Math.toDegrees(atan2(y - uy, x - ux))
        return if (a < 0.0) a + 360.0 else a
    }

    val a1 = deg(x1, y1)
    val a2 = deg(x2, y2)
    val a3 = deg(x3, y3)

    fun ccwDiff(from: Double, to: Double): Double {
        val diff = (to - from) % 360.0
        return if (diff < 0.0) diff + 360.0 else diff
    }

    val ccw12 = ccwDiff(a1, a2)
    val ccw13 = ccwDiff(a1, a3)
    val goesCcw = ccw12 <= ccw13
    val totalSweep = if (goesCcw) ccw13 else (360.0 - ccw13)

    val out = ArrayList<Pt2D>(steps + 1)
    val startIdx = if (includeFirst) 0 else 1
    for (s in startIdx..steps) {
        val frac = s.toDouble() / steps.toDouble()
        val curDeg = if (goesCcw) a1 + totalSweep * frac else a1 - totalSweep * frac
        val rad = Math.toRadians(curDeg)
        out.add(
            Pt2D(
                x = (ux + r * cos(rad)).toFloat(),
                y = (uy + r * sin(rad)).toFloat()
            )
        )
    }
    if (out.isNotEmpty()) {
        out[out.lastIndex] = pEnd
    }
    return out
}

/**
 * 局部重建弧线/折线：仅对拖动控制点相邻的局部区段进行平滑衔接，
 * 其余未受影响区段保持原曲线形态，避免拖动某个控制点时整条线发生跳动。
 */
private fun buildPartialArcPoints(
    pts: List<Pt2D>,
    changedIndex: Int? = null,
    existingPoints: List<Pt2D>? = null
): List<Pt2D> {
    if (pts.size < 3) return pts

    val segmentCount = pts.size - 2
    val segmentLists = ArrayList<List<Pt2D>>(segmentCount)

    for (s in 0 until segmentCount) {
        val pStart = pts[s]
        val pMid = pts[s + 1]
        val pEnd = pts[s + 2]
        val segPts = sampleThreePointArc(
            pStart = pStart,
            pMid = pMid,
            pEnd = pEnd,
            includeFirst = (s == 0),
            steps = 18
        )
        segmentLists.add(segPts)
    }

    val combined = ArrayList<Pt2D>()
    for (s in segmentLists.indices) {
        val seg = segmentLists[s]
        if (seg.isEmpty()) continue
        if (combined.isEmpty()) {
            combined.addAll(seg)
        } else {
            val prevLast = combined.last()
            val curFirst = seg.first()
            val affectedByEdit = changedIndex != null && (changedIndex in s..(s + 2))
            if (affectedByEdit && hypot(prevLast.x - curFirst.x, prevLast.y - curFirst.y) > 1e-4f) {
                val blendSteps = min(6, seg.size)
                for (b in 0 until blendSteps) {
                    val t = (b + 1).toFloat() / (blendSteps + 1).toFloat()
                    val targetPt = seg[b]
                    val blended = Pt2D(
                        x = prevLast.x * (1f - t) + targetPt.x * t,
                        y = prevLast.y * (1f - t) + targetPt.y * t
                    )
                    if (b == 0) {
                        combined[combined.lastIndex] = blended
                    } else {
                        combined.add(blended)
                    }
                }
                for (k in blendSteps until seg.size) {
                    combined.add(seg[k])
                }
            } else {
                combined.addAll(seg)
            }
        }
    }

    if (combined.size >= 2) {
        combined[0] = pts.first()
        combined[combined.lastIndex] = pts.last()
    }
    return if (combined.size >= 2) combined else existingPoints ?: pts
}

private fun buildMultiPointArcPolyline(
    id: Int,
    layer: String,
    pts: List<Pt2D>,
    colorArgb: Int?,
    dxfColorIndex: Int?,
    sourceZipEntry: String? = null
): DxfEntity.PolylineEntity? {
    if (pts.size < 3) return null
    val sampled = buildPartialArcPoints(pts)
    if (sampled.size < 2) return null
    return DxfEntity.PolylineEntity(
        id = id,
        layer = layer,
        points = sampled,
        closed = false,
        isInternal = false,
        colorArgb = colorArgb,
        dxfColorIndex = dxfColorIndex,
        controlPoints = pts,
        isSmoothArc = true,
        sourceZipEntry = sourceZipEntry
    )
}

private fun rebuildEditedPolyline(
    entity: DxfEntity.PolylineEntity,
    newControlPts: List<Pt2D>,
    editedIndex: Int
): DxfEntity.PolylineEntity {
    if (newControlPts.size < 2) return entity
    return if (entity.isSmoothArc && newControlPts.size >= 3) {
        val updatedPts = buildPartialArcPoints(
            pts = newControlPts,
            changedIndex = editedIndex,
            existingPoints = entity.points
        )
        entity.copy(
            points = updatedPts,
            controlPoints = newControlPts
        )
    } else {
        val updatedPts = entity.points.toMutableList()
        if (editedIndex in updatedPts.indices) {
            updatedPts[editedIndex] = newControlPts[editedIndex]
        } else {
            return entity.copy(points = newControlPts, controlPoints = newControlPts)
        }
        entity.copy(
            points = updatedPts,
            controlPoints = newControlPts,
            isSmoothArc = false
        )
    }
}

private object DxfParser {
    fun readAllBytes(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16384)
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    fun decodeText(bytes: ByteArray): String {
        val gb18030 = try {
            String(bytes, Charset.forName("GB18030"))
        } catch (_: Exception) {
            null
        }
        val utf8 = String(bytes, Charsets.UTF_8)

        if (gb18030 != null && (gb18030.contains("ENTITIES") || gb18030.contains("SECTION"))) {
            val gbBad = gb18030.count { it == '\ufffd' }
            val utf8Bad = utf8.count { it == '\ufffd' }
            if (gbBad <= utf8Bad) return gb18030
        }
        return utf8
    }

    private fun looksLikePlainText(bytes: ByteArray): Boolean {
        if (bytes.isEmpty()) return false
        val sampleLen = min(bytes.size, 8192)
        var nonPrintable = 0
        for (i in 0 until sampleLen) {
            val b = bytes[i].toInt() and 0xFF
            if (b == 0x00 || (b < 0x09) || (b in 0x0E..0x1F) || b == 0x7F) {
                nonPrintable++
            }
        }
        return nonPrintable.toFloat() / sampleLen.toFloat() < 0.05f
    }

    private fun cleanAndFilterText(raw: String): String? {
        val step1 = raw
            .replace("\\P", "\n")
            .replace("\\p", "\n")
            .replace(Regex("\\\\[FfHhCcQqWwAaTt][^;]*;"), "")
            .replace("{", "")
            .replace("}", "")
            .replace("\ufffd", "")
            .replace("◆", "")
            .replace(Regex("[\\x00-\\x09\\x0B-\\x1F\\x7F]"), "")

        val cleaned = step1
            .split("\n")
            .map { s -> s.replace(Regex("\\s+"), " ").trim() }
            .filter { s -> s.isNotEmpty() }
            .filterNot { s ->
                s.matches(Regex("^#\\s*\\d+$")) || s.matches(Regex("^[Pp]\\d+$"))
            }
            .joinToString("\n")
            .trim()

        return if (cleaned.isEmpty()) null else cleaned
    }

    private fun isInternalLayer(layer: String, isClosed: Boolean = false): Boolean {
        val l = layer.lowercase(Locale.ROOT)
        if (l.contains("内") || l.contains("省") || l.contains("折") || l.contains("辅助") ||
            l.contains("内部") || l.contains("internal") || l.contains("dart") || l.contains("fold")
        ) {
            return true
        }
        if (l.contains("外") || l.contains("轮廓") || l.contains("裁片") || l.contains("outline") || l.contains("cut")) {
            return false
        }
        return !isClosed
    }

    private fun aciToArgb(aci: Int?): Int? = when (aci) {
        1 -> Color(0xFFEF4444).toArgb()
        2 -> Color(0xFFFACC15).toArgb()
        3 -> Color(0xFF22C55E).toArgb()
        else -> null
    }

    private fun sampleEllipse(
        cx: Float,
        cy: Float,
        mx: Float,
        my: Float,
        ratio: Float,
        startParam: Float,
        endParam: Float
    ): List<Pt2D> {
        val majorLen = hypot(mx, my)
        if (majorLen <= 1e-5f) return emptyList()
        val rot = atan2(my, mx)
        val minorLen = majorLen * (if (ratio == 0f) 1f else abs(ratio))
        var sweep = endParam - startParam
        if (abs(sweep) <= 1e-5f) {
            sweep = (PI * 2.0).toFloat()
        } else if (sweep < 0f) {
            sweep += (PI * 2.0).toFloat()
        }
        val steps = 36
        val pts = ArrayList<Pt2D>(steps + 1)
        val cosRot = cos(rot)
        val sinRot = sin(rot)
        for (i in 0..steps) {
            val t = startParam + sweep * (i.toFloat() / steps.toFloat())
            val lx = majorLen * cos(t)
            val ly = minorLen * sin(t)
            pts.add(
                Pt2D(
                    x = cx + lx * cosRot - ly * sinRot,
                    y = cy + lx * sinRot + ly * cosRot
                )
            )
        }
        return pts
    }

    fun parseBytes(
        bytes: ByteArray,
        startId: Int = 1,
        layerPrefix: String? = null,
        sourceZipEntry: String? = null
    ): Pair<DxfModel, Int> {
        val headerPrefix = String(bytes.copyOfRange(0, min(bytes.size, 32)), Charsets.US_ASCII)
        if (headerPrefix.startsWith("AutoCAD Binary DXF")) {
            return DxfModel(emptyList(), 0f, 0f, 100f, 100f, isBinaryDxf = true) to startId
        }

        val text = decodeText(bytes)
        val lines = text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()

        val blocks = mutableMapOf<String, MutableList<DxfEntity>>()
        val entities = mutableListOf<DxfEntity>()
        var nextId = startId

        var section = ""
        var sawSectionZero = false
        var inBlocks = false
        var inEntities = false
        var currentBlockName: String? = null
        var inBlockEntities = false

        var currentType: String? = null
        val pairs = mutableListOf<Pair<Int, String>>()

        fun formatLayer(rawLayer: String): String =
            if (layerPrefix.isNullOrBlank()) rawLayer else "$layerPrefix/$rawLayer"

        fun flushEntity() {
            val type = currentType ?: return
            val targetList = if (inBlockEntities && currentBlockName != null) {
                blocks.getOrPut(currentBlockName!!) { mutableListOf() }
            } else {
                entities
            }

            fun strVal(code: Int, default: String = "0"): String =
                pairs.firstOrNull { it.first == code }?.second ?: default

            fun floatVal(code: Int, default: Float = 0f): Float =
                strVal(code, default.toString()).toFloatOrNull() ?: default

            fun intVal(code: Int, default: Int = 0): Int =
                strVal(code, default.toString()).toIntOrNull() ?: default

            val layer = formatLayer(strVal(8, "0"))
            val rawColor = pairs.firstOrNull { it.first == 62 }?.second?.toIntOrNull()
            val mappedColor = aciToArgb(rawColor)

            when (type) {
                "LINE" -> {
                    val p1 = Pt2D(floatVal(10), floatVal(20))
                    val p2 = Pt2D(floatVal(11), floatVal(21))
                    targetList.add(
                        DxfEntity.LineEntity(
                            id = nextId++,
                            layer = layer,
                            start = p1,
                            end = p2,
                            isInternal = isInternalLayer(layer, isClosed = false),
                            colorArgb = mappedColor,
                            dxfColorIndex = rawColor,
                            sourceZipEntry = sourceZipEntry
                        )
                    )
                }
                "LWPOLYLINE" -> {
                    val pts = mutableListOf<Pt2D>()
                    var pendingX: Float? = null
                    for ((code, value) in pairs) {
                        if (code == 10) {
                            pendingX = value.toFloatOrNull()
                        } else if (code == 20 && pendingX != null) {
                            val y = value.toFloatOrNull()
                            if (y != null) {
                                pts.add(Pt2D(pendingX, y))
                            }
                            pendingX = null
                        }
                    }
                    val closed = (intVal(70, 0) and 1) == 1
                    if (pts.size >= 2) {
                        targetList.add(
                            DxfEntity.PolylineEntity(
                                id = nextId++,
                                layer = layer,
                                points = pts,
                                closed = closed,
                                isInternal = isInternalLayer(layer, isClosed = closed),
                                colorArgb = mappedColor,
                                dxfColorIndex = rawColor,
                                sourceZipEntry = sourceZipEntry
                            )
                        )
                    }
                }
                "POLYLINE" -> {
                    val closed = (intVal(70, 0) and 1) == 1
                    targetList.add(
                        DxfEntity.PolylineEntity(
                            id = nextId++,
                            layer = layer,
                            points = mutableListOf(),
                            closed = closed,
                            isInternal = isInternalLayer(layer, isClosed = closed),
                            colorArgb = mappedColor,
                            dxfColorIndex = rawColor,
                            sourceZipEntry = sourceZipEntry
                        )
                    )
                }
                "VERTEX" -> {
                    val lastPoly = targetList.lastOrNull() as? DxfEntity.PolylineEntity
                    if (lastPoly != null && lastPoly.points is MutableList) {
                        lastPoly.points.add(Pt2D(floatVal(10), floatVal(20)))
                    }
                }
                "SEQEND" -> Unit
                "CIRCLE" -> {
                    val r = floatVal(40)
                    if (r > 0f) {
                        targetList.add(
                            DxfEntity.CircleEntity(
                                id = nextId++,
                                layer = layer,
                                center = Pt2D(floatVal(10), floatVal(20)),
                                radius = r,
                                isInternal = true,
                                colorArgb = mappedColor,
                                dxfColorIndex = rawColor,
                                sourceZipEntry = sourceZipEntry
                            )
                        )
                    }
                }
                "ARC" -> {
                    val r = floatVal(40)
                    if (r > 0f) {
                        targetList.add(
                            DxfEntity.ArcEntity(
                                id = nextId++,
                                layer = layer,
                                center = Pt2D(floatVal(10), floatVal(20)),
                                radius = r,
                                startAngleDeg = floatVal(50),
                                endAngleDeg = floatVal(51),
                                isInternal = isInternalLayer(layer, isClosed = false),
                                colorArgb = mappedColor,
                                dxfColorIndex = rawColor,
                                sourceZipEntry = sourceZipEntry
                            )
                        )
                    }
                }
                "TEXT" -> {
                    val filtered = cleanAndFilterText(strVal(1, ""))
                    if (filtered != null) {
                        val alignX = floatVal(11, 0f)
                        val alignY = floatVal(21, 0f)
                        val pos = if (alignX != 0f || alignY != 0f) {
                            Pt2D(alignX, alignY)
                        } else {
                            Pt2D(floatVal(10), floatVal(20))
                        }
                        val h = max(floatVal(40, 12f), 2f)
                        targetList.add(
                            DxfEntity.TextEntity(
                                id = nextId++,
                                layer = layer,
                                position = pos,
                                text = filtered,
                                height = h,
                                rotationDeg = floatVal(50, 0f),
                                isInternal = false,
                                colorArgb = mappedColor,
                                dxfColorIndex = rawColor,
                                sourceZipEntry = sourceZipEntry
                            )
                        )
                    }
                }
                "MTEXT" -> {
                    val sb = StringBuilder()
                    for ((code, value) in pairs) {
                        if (code == 1 || code == 3) {
                            sb.append(value)
                        }
                    }
                    val cleaned = cleanAndFilterText(sb.toString())
                    if (cleaned != null) {
                        val h = max(floatVal(40, 12f), 2f)
                        val rotDeg = if (abs(floatVal(11, 0f)) > 1e-4f || abs(floatVal(21, 0f)) > 1e-4f) {
                            (atan2(floatVal(21), floatVal(11)) * 180.0 / PI).toFloat()
                        } else {
                            floatVal(50, 0f)
                        }
                        targetList.add(
                            DxfEntity.TextEntity(
                                id = nextId++,
                                layer = layer,
                                position = Pt2D(floatVal(10), floatVal(20)),
                                text = cleaned,
                                height = h,
                                rotationDeg = rotDeg,
                                isInternal = false,
                                colorArgb = mappedColor,
                                dxfColorIndex = rawColor,
                                sourceZipEntry = sourceZipEntry
                            )
                        )
                    }
                }
                "ELLIPSE" -> {
                    val pts = sampleEllipse(
                        cx = floatVal(10),
                        cy = floatVal(20),
                        mx = floatVal(11),
                        my = floatVal(21),
                        ratio = floatVal(40, 1f),
                        startParam = floatVal(41, 0f),
                        endParam = floatVal(42, (PI * 2.0).toFloat())
                    )
                    if (pts.size >= 2) {
                        val isFull = abs((floatVal(42) - floatVal(41)) - (PI * 2.0).toFloat()) < 1e-3f ||
                            abs(floatVal(42) - floatVal(41)) < 1e-5f
                        targetList.add(
                            DxfEntity.PolylineEntity(
                                id = nextId++,
                                layer = layer,
                                points = pts,
                                closed = isFull,
                                isInternal = isInternalLayer(layer, isClosed = isFull),
                                colorArgb = mappedColor,
                                dxfColorIndex = rawColor,
                                sourceZipEntry = sourceZipEntry
                            )
                        )
                    }
                }
                "SPLINE" -> {
                    val ctrlPts = mutableListOf<Pt2D>()
                    var pendingX: Float? = null
                    for ((code, value) in pairs) {
                        if (code == 10) {
                            pendingX = value.toFloatOrNull()
                        } else if (code == 20 && pendingX != null) {
                            val y = value.toFloatOrNull()
                            if (y != null) {
                                ctrlPts.add(Pt2D(pendingX, y))
                            }
                            pendingX = null
                        }
                    }
                    if (ctrlPts.size >= 2) {
                        val closed = (intVal(70, 0) and 1) == 1
                        targetList.add(
                            DxfEntity.PolylineEntity(
                                id = nextId++,
                                layer = layer,
                                points = ctrlPts,
                                closed = closed,
                                isInternal = isInternalLayer(layer, isClosed = closed),
                                colorArgb = mappedColor,
                                dxfColorIndex = rawColor,
                                sourceZipEntry = sourceZipEntry
                            )
                        )
                    }
                }
                "INSERT" -> {
                    val blockName = strVal(2, "")
                    val insX = floatVal(10)
                    val insY = floatVal(20)
                    val sx = floatVal(41, 1f).let { if (it == 0f) 1f else it }
                    val sy = floatVal(42, 1f).let { if (it == 0f) 1f else it }
                    val rotDeg = floatVal(50, 0f)
                    val rotRad = rotDeg * (PI / 180.0).toFloat()
                    val cosR = cos(rotRad)
                    val sinR = sin(rotRad)

                    fun xform(pt: Pt2D): Pt2D {
                        val rx = pt.x * sx
                        val ry = pt.y * sy
                        return Pt2D(
                            x = insX + rx * cosR - ry * sinR,
                            y = insY + rx * sinR + ry * cosR
                        )
                    }

                    blocks[blockName]?.forEach { bEnt ->
                        val mappedLayer = if (bEnt.layer == "0") layer else bEnt.layer
                        val effArgb = bEnt.colorArgb ?: mappedColor
                        val effIdx = bEnt.dxfColorIndex ?: rawColor
                        when (bEnt) {
                            is DxfEntity.LineEntity -> {
                                targetList.add(
                                    DxfEntity.LineEntity(
                                        id = nextId++,
                                        layer = mappedLayer,
                                        start = xform(bEnt.start),
                                        end = xform(bEnt.end),
                                        isInternal = isInternalLayer(mappedLayer, isClosed = false),
                                        colorArgb = effArgb,
                                        dxfColorIndex = effIdx,
                                        sourceZipEntry = sourceZipEntry
                                    )
                                )
                            }
                            is DxfEntity.PolylineEntity -> {
                                targetList.add(
                                    DxfEntity.PolylineEntity(
                                        id = nextId++,
                                        layer = mappedLayer,
                                        points = bEnt.points.map(::xform),
                                        closed = bEnt.closed,
                                        isInternal = isInternalLayer(mappedLayer, isClosed = bEnt.closed),
                                        colorArgb = effArgb,
                                        dxfColorIndex = effIdx,
                                        sourceZipEntry = sourceZipEntry
                                    )
                                )
                            }
                            is DxfEntity.CircleEntity -> {
                                targetList.add(
                                    DxfEntity.CircleEntity(
                                        id = nextId++,
                                        layer = mappedLayer,
                                        center = xform(bEnt.center),
                                        radius = bEnt.radius * abs(sx),
                                        isInternal = true,
                                        colorArgb = effArgb,
                                        dxfColorIndex = effIdx,
                                        sourceZipEntry = sourceZipEntry
                                    )
                                )
                            }
                            is DxfEntity.ArcEntity -> {
                                targetList.add(
                                    DxfEntity.ArcEntity(
                                        id = nextId++,
                                        layer = mappedLayer,
                                        center = xform(bEnt.center),
                                        radius = bEnt.radius * abs(sx),
                                        startAngleDeg = bEnt.startAngleDeg + rotDeg,
                                        endAngleDeg = bEnt.endAngleDeg + rotDeg,
                                        isInternal = isInternalLayer(mappedLayer, isClosed = false),
                                        colorArgb = effArgb,
                                        dxfColorIndex = effIdx,
                                        sourceZipEntry = sourceZipEntry
                                    )
                                )
                            }
                            is DxfEntity.TextEntity -> {
                                targetList.add(
                                    DxfEntity.TextEntity(
                                        id = nextId++,
                                        layer = mappedLayer,
                                        position = xform(bEnt.position),
                                        text = bEnt.text,
                                        height = max(bEnt.height * abs(sy), 2f),
                                        rotationDeg = bEnt.rotationDeg + rotDeg,
                                        isInternal = false,
                                        colorArgb = effArgb,
                                        dxfColorIndex = effIdx,
                                        sourceZipEntry = sourceZipEntry
                                    )
                                )
                            }
                        }
                    }
                }
            }
            currentType = null
            pairs.clear()
        }

        var i = 0
        while (i + 1 < lines.size) {
            val code = lines[i].toIntOrNull()
            val value = lines[i + 1]
            i += 2
            if (code == null) continue

            if (code == 0 && value == "SECTION") {
                flushEntity()
                section = ""
                sawSectionZero = true
                pairs.clear()
                continue
            }
            if (code == 2 && sawSectionZero && section.isEmpty()) {
                section = value
                inBlocks = section == "BLOCKS"
                inEntities = section == "ENTITIES"
                sawSectionZero = false
                pairs.clear()
                continue
            }
            sawSectionZero = false

            if (code == 0 && value == "ENDSEC") {
                flushEntity()
                inBlocks = false
                inEntities = false
                inBlockEntities = false
                currentBlockName = null
                section = ""
                pairs.clear()
                continue
            }

            if (inBlocks) {
                if (code == 0 && value == "BLOCK") {
                    flushEntity()
                    inBlockEntities = false
                    currentBlockName = null
                    pairs.clear()
                    continue
                }
                if (code == 0 && value == "ENDBLK") {
                    flushEntity()
                    inBlockEntities = false
                    currentBlockName = null
                    pairs.clear()
                    continue
                }
                if (!inBlockEntities && code == 2) {
                    currentBlockName = value
                }
                if (code == 0 && value != "BLOCK" && value != "ENDBLK") {
                    if (currentBlockName != null) {
                        inBlockEntities = true
                    }
                    flushEntity()
                    currentType = value
                    continue
                }
            }

            if (inEntities || inBlockEntities) {
                if (code == 0) {
                    flushEntity()
                    currentType = value
                } else {
                    pairs.add(code to value)
                }
            }
        }
        flushEntity()

        val b = computeBounds(entities)
        return DxfModel(entities, b[0], b[1], b[2], b[3], isBinaryDxf = false) to nextId
    }

    fun parse(input: InputStream): DxfModel = parseBytes(readAllBytes(input), startId = 1).first

    /**
     * 解析 Gerber / 服装裁片轮廓与绘图轨迹文本条目：
     * 支持 X..Y.. 指令（含 MOVE/LINE/PEN/D01/D02/G00/G01）、逗号/空格坐标对、
     * 裁片分段标记（PIECE/PN/PART/BLOCK/NAME）及闭合轮廓检测。
     */
    fun parseGerberAsciiEntry(
        bytes: ByteArray,
        entryName: String,
        startId: Int
    ): Pair<List<DxfEntity>, Int> {
        val text = decodeText(bytes)
        val out = mutableListOf<DxfEntity>()
        var id = startId
        var currentPts = mutableListOf<Pt2D>()
        var currentPiece = entryName
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .substringBeforeLast('.')
            .ifBlank { "GERBER" }

        fun flushPts() {
            if (currentPts.size >= 2) {
                val first = currentPts.first()
                val last = currentPts.last()
                val closed = currentPts.size >= 3 && hypot(last.x - first.x, last.y - first.y) < 0.25f
                val cleanPts = if (closed && currentPts.size > 3) {
                    currentPts.dropLast(1)
                } else {
                    currentPts.toList()
                }
                out.add(
                    DxfEntity.PolylineEntity(
                        id = id++,
                        layer = "GBR:$currentPiece",
                        points = cleanPts,
                        closed = closed,
                        isInternal = false,
                        colorArgb = null,
                        dxfColorIndex = null,
                        sourceZipEntry = entryName
                    )
                )
            }
            currentPts = mutableListOf()
        }

        val xyRegex = Regex("""X\s*([+-]?\d+(?:\.\d+)?)\s*[,;:\s]*Y\s*([+-]?\d+(?:\.\d+)?)""", RegexOption.IGNORE_CASE)
        val numPairRegex = Regex("""^\s*([+-]?\d+(?:\.\d+)?)\s*[,;\s]\s*([+-]?\d+(?:\.\d+)?)\s*$""")
        val pieceRegex = Regex("""^(?:PIECE|PN|PART|CUT|BN|LAYER|NAME)\s*[:=\s]\s*(.+)$""", RegexOption.IGNORE_CASE)

        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim().removeSuffix("*").trim()
            if (line.isEmpty()) continue
            val upper = line.uppercase(Locale.ROOT)

            val pieceMatch = pieceRegex.find(line)
            if (pieceMatch != null) {
                flushPts()
                val partName = pieceMatch.groupValues[1].trim()
                if (partName.isNotBlank()) currentPiece = partName
                continue
            }

            if (upper == "END" || upper == "EOF" || upper.startsWith("END ") || upper == "M02" || upper == "M30") {
                flushPts()
                continue
            }

            val xyMatch = xyRegex.find(line)
            if (xyMatch != null) {
                val x = xyMatch.groupValues[1].toFloatOrNull()
                val y = xyMatch.groupValues[2].toFloatOrNull()
                if (x != null && y != null && x.isFinite() && y.isFinite()) {
                    val isMove = upper.startsWith("M") ||
                        upper.startsWith("MOVE") ||
                        upper.startsWith("PNT") ||
                        upper.startsWith("PU") ||
                        upper.startsWith("G00") ||
                        upper.contains("D02")
                    if (isMove && currentPts.size >= 2) {
                        flushPts()
                    }
                    currentPts.add(Pt2D(x, y))
                }
                continue
            }

            val pairMatch = numPairRegex.find(line)
            if (pairMatch != null) {
                val x = pairMatch.groupValues[1].toFloatOrNull()
                val y = pairMatch.groupValues[2].toFloatOrNull()
                if (x != null && y != null && x.isFinite() && y.isFinite()) {
                    currentPts.add(Pt2D(x, y))
                }
            } else if (currentPts.size >= 2) {
                flushPts()
            }
        }
        flushPts()
        return out to id
    }

    /**
     * 扫描 Gerber ZIP 内所有非目录条目（支持多级子目录），
     * 优先解析 .dxf 裁片与各类文本制版/绘图条目。
     */
    fun parseZipArchiveWithSession(input: InputStream, startId: Int = 1): Triple<DxfModel, Int, ZipArchiveSession> {
        val allEntities = mutableListOf<DxfEntity>()
        val sourceEntries = mutableListOf<ZipSourceEntry>()
        var nextId = startId
        var parsedEntryCount = 0

        ZipInputStream(input).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                if (entry.isDirectory) {
                    zis.closeEntry()
                    continue
                }
                val entryBytes = readAllBytes(zis)
                zis.closeEntry()

                val cleanName = entry.name.trimStart('/')
                val nameLower = cleanName.lowercase(Locale.ROOT)
                val shortLayer = cleanName
                    .substringAfterLast('/')
                    .substringAfterLast('\\')
                    .substringBeforeLast('.')
                    .ifBlank { "ZIP" }
                val isText = entryBytes.isNotEmpty() && looksLikePlainText(entryBytes)
                val sep = if (isText) {
                    val sample = decodeText(entryBytes)
                    if (sample.contains("\r\n")) "\r\n" else "\n"
                } else {
                    "\n"
                }

                sourceEntries.add(
                    ZipSourceEntry(
                        name = cleanName,
                        rawBytes = entryBytes,
                        parsedAsText = isText,
                        lineSeparator = sep
                    )
                )

                if (entryBytes.isEmpty()) continue

                if (nameLower.endsWith(".dxf")) {
                    val (subModel, updatedId) = parseBytes(
                        bytes = entryBytes,
                        startId = nextId,
                        layerPrefix = shortLayer,
                        sourceZipEntry = cleanName
                    )
                    nextId = updatedId
                    if (subModel.entities.isNotEmpty()) {
                        allEntities.addAll(subModel.entities)
                        parsedEntryCount++
                    }
                } else if (isText) {
                    val (gbrEntities, updatedId) = parseGerberAsciiEntry(
                        bytes = entryBytes,
                        entryName = cleanName,
                        startId = nextId
                    )
                    nextId = updatedId
                    if (gbrEntities.isNotEmpty()) {
                        allEntities.addAll(gbrEntities)
                        parsedEntryCount++
                    }
                }
            }
        }

        val b = computeBounds(allEntities)
        val model = DxfModel(
            entities = allEntities,
            minX = b[0],
            minY = b[1],
            maxX = b[2],
            maxY = b[3],
            isBinaryDxf = false
        )
        return Triple(model, nextId, ZipArchiveSession(sourceEntries, parsedEntryCount))
    }

    fun exportGerberZip(
        session: ZipArchiveSession?,
        model: DxfModel,
        out: OutputStream
    ) {
        val entitiesByEntry = model.entities
            .filter { !it.sourceZipEntry.isNullOrBlank() }
            .groupBy { it.sourceZipEntry!! }
        val unassignedEntities = model.entities.filter { it.sourceZipEntry.isNullOrBlank() }

        ZipOutputStream(out).use { zos ->
            if (session != null && session.entries.isNotEmpty()) {
                for (src in session.entries) {
                    zos.putNextEntry(ZipEntry(src.name))
                    val matched = entitiesByEntry[src.name]
                    if (src.parsedAsText && matched != null && matched.isNotEmpty()) {
                        val sb = StringBuilder()
                        val sep = src.lineSeparator
                        for (ent in matched) {
                            when (ent) {
                                is DxfEntity.LineEntity -> {
                                    sb.append("MOVE X").append(String.format(Locale.US, "%.3f", ent.start.x))
                                        .append(" Y").append(String.format(Locale.US, "%.3f", ent.start.y)).append(sep)
                                    sb.append("LINE X").append(String.format(Locale.US, "%.3f", ent.end.x))
                                        .append(" Y").append(String.format(Locale.US, "%.3f", ent.end.y)).append(sep)
                                }
                                is DxfEntity.PolylineEntity -> {
                                    if (ent.points.size >= 2) {
                                        sb.append("MOVE X").append(String.format(Locale.US, "%.3f", ent.points.first().x))
                                            .append(" Y").append(String.format(Locale.US, "%.3f", ent.points.first().y)).append(sep)
                                        for (i in 1 until ent.points.size) {
                                            val pt = ent.points[i]
                                            sb.append("LINE X").append(String.format(Locale.US, "%.3f", pt.x))
                                                .append(" Y").append(String.format(Locale.US, "%.3f", pt.y)).append(sep)
                                        }
                                        if (ent.closed) {
                                            val first = ent.points.first()
                                            sb.append("LINE X").append(String.format(Locale.US, "%.3f", first.x))
                                                .append(" Y").append(String.format(Locale.US, "%.3f", first.y)).append(sep)
                                        }
                                    }
                                }
                                else -> Unit
                            }
                        }
                        zos.write(sb.toString().toByteArray(Charsets.UTF_8))
                    } else {
                        zos.write(src.rawBytes)
                    }
                    zos.closeEntry()
                }
            }

            val extraOrAll = if (session == null) model.entities else unassignedEntities
            if (extraOrAll.isNotEmpty()) {
                zos.putNextEntry(ZipEntry("custom_pattern.gbr"))
                val sb = StringBuilder()
                for (ent in extraOrAll) {
                    when (ent) {
                        is DxfEntity.LineEntity -> {
                            sb.append("MOVE X").append(String.format(Locale.US, "%.3f", ent.start.x))
                                .append(" Y").append(String.format(Locale.US, "%.3f", ent.start.y)).append('\n')
                            sb.append("LINE X").append(String.format(Locale.US, "%.3f", ent.end.x))
                                .append(" Y").append(String.format(Locale.US, "%.3f", ent.end.y)).append('\n')
                        }
                        is DxfEntity.PolylineEntity -> {
                            if (ent.points.size >= 2) {
                                sb.append("MOVE X").append(String.format(Locale.US, "%.3f", ent.points.first().x))
                                    .append(" Y").append(String.format(Locale.US, "%.3f", ent.points.first().y)).append('\n')
                                for (i in 1 until ent.points.size) {
                                    val pt = ent.points[i]
                                    sb.append("LINE X").append(String.format(Locale.US, "%.3f", pt.x))
                                        .append(" Y").append(String.format(Locale.US, "%.3f", pt.y)).append('\n')
                                }
                                if (ent.closed) {
                                    val first = ent.points.first()
                                    sb.append("LINE X").append(String.format(Locale.US, "%.3f", first.x))
                                        .append(" Y").append(String.format(Locale.US, "%.3f", first.y)).append('\n')
                                }
                            }
                        }
                        else -> Unit
                    }
                }
                zos.write(sb.toString().toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            zos.finish()
        }
        out.flush()
    }

    fun exportDxf(model: DxfModel, out: OutputStream) {
        val sb = StringBuilder()
        fun pair(code: Int, value: Any) {
            sb.append(code).append('\n').append(value).append('\n')
        }

        pair(0, "SECTION")
        pair(2, "ENTITIES")

        for (ent in model.entities) {
            when (ent) {
                is DxfEntity.LineEntity -> {
                    pair(0, "LINE")
                    pair(8, ent.layer)
                    ent.dxfColorIndex?.let { pair(62, it) }
                    pair(10, ent.start.x)
                    pair(20, ent.start.y)
                    pair(30, 0.0)
                    pair(11, ent.end.x)
                    pair(21, ent.end.y)
                    pair(31, 0.0)
                }
                is DxfEntity.PolylineEntity -> {
                    if (ent.points.size >= 2) {
                        pair(0, "LWPOLYLINE")
                        pair(8, ent.layer)
                        ent.dxfColorIndex?.let { pair(62, it) }
                        pair(90, ent.points.size)
                        pair(70, if (ent.closed) 1 else 0)
                        for (p in ent.points) {
                            pair(10, p.x)
                            pair(20, p.y)
                        }
                    }
                }
                is DxfEntity.CircleEntity -> {
                    pair(0, "CIRCLE")
                    pair(8, ent.layer)
                    ent.dxfColorIndex?.let { pair(62, it) }
                    pair(10, ent.center.x)
                    pair(20, ent.center.y)
                    pair(30, 0.0)
                    pair(40, ent.radius)
                }
                is DxfEntity.ArcEntity -> {
                    pair(0, "ARC")
                    pair(8, ent.layer)
                    ent.dxfColorIndex?.let { pair(62, it) }
                    pair(10, ent.center.x)
                    pair(20, ent.center.y)
                    pair(30, 0.0)
                    pair(40, ent.radius)
                    pair(50, ent.startAngleDeg)
                    pair(51, ent.endAngleDeg)
                }
                is DxfEntity.TextEntity -> {
                    pair(0, "TEXT")
                    pair(8, ent.layer)
                    ent.dxfColorIndex?.let { pair(62, it) }
                    pair(10, ent.position.x)
                    pair(20, ent.position.y)
                    pair(30, 0.0)
                    pair(40, ent.height)
                    pair(1, ent.text.replace("\n", " "))
                    pair(50, ent.rotationDeg)
                }
            }
        }

        pair(0, "ENDSEC")
        pair(0, "EOF")
        out.write(sb.toString().toByteArray(Charset.forName("GB18030")))
        out.flush()
    }

    fun exportScaleOnePdf(model: DxfModel, unit: LengthUnit, out: OutputStream) {
        val b = computeBounds(model.entities, includeTexts = false)
        val minX = b[0]
        val minY = b[1]
        val maxX = b[2]
        val maxY = b[3]

        val cmPerUnit = unit.cmFactor
        val marginCm = 1.5f
        val widthCm = max((maxX - minX) * cmPerUnit + marginCm * 2f, 5f)
        val heightCm = max((maxY - minY) * cmPerUnit + marginCm * 2f, 5f)
        val cmToPt = 72.0 / 2.54

        val pageWidthPt = max((widthCm * cmToPt).toInt(), 72)
        val pageHeightPt = max((heightCm * cmToPt).toInt(), 72)

        val pdf = PdfDocument()
        val pageInfo = PdfDocument.PageInfo.Builder(pageWidthPt, pageHeightPt, 1).create()
        val page = pdf.startPage(pageInfo)
        val canvas = page.canvas

        val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.BLACK
            style = Paint.Style.STROKE
            strokeWidth = 0.85f
        }
        val dashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.DKGRAY
            style = Paint.Style.STROKE
            strokeWidth = 0.65f
            pathEffect = DashPathEffect(floatArrayOf(4f, 3f), 0f)
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.BLACK
            textSize = 9f
        }
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.parseColor("#C084FC")
            style = Paint.Style.STROKE
            strokeWidth = 1.1f
            pathEffect = DashPathEffect(floatArrayOf(5f, 3f), 0f)
        }

        val originXCm = marginCm - minX * cmPerUnit
        val originYCm = marginCm + maxY * cmPerUnit

        fun toPt(pt: Pt2D): Pair<Float, Float> {
            val xPt = ((originXCm + pt.x * cmPerUnit) * cmToPt).toFloat()
            val yPt = ((originYCm - pt.y * cmPerUnit) * cmToPt).toFloat()
            return xPt to yPt
        }

        fun paintFor(ent: DxfEntity): Paint {
            if (ent.colorArgb != null) {
                return Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = ent.colorArgb!!
                    style = Paint.Style.STROKE
                    strokeWidth = 1.4f
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                }
            }
            return if (ent.isInternal) dashPaint else basePaint
        }

        for (ent in model.entities) {
            val p = paintFor(ent)
            if (ent is DxfEntity.PolylineEntity && ent.showShadow && ent.shadowPoints.size >= 2) {
                val sPath = android.graphics.Path()
                val (sx, sy) = toPt(ent.shadowPoints.first())
                sPath.moveTo(sx, sy)
                for (idx in 1 until ent.shadowPoints.size) {
                    val (px, py) = toPt(ent.shadowPoints[idx])
                    sPath.lineTo(px, py)
                }
                if (ent.closed) sPath.close()
                canvas.drawPath(sPath, shadowPaint)
            }

            when (ent) {
                is DxfEntity.LineEntity -> {
                    val (x1, y1) = toPt(ent.start)
                    val (x2, y2) = toPt(ent.end)
                    canvas.drawLine(x1, y1, x2, y2, p)
                }
                is DxfEntity.PolylineEntity -> {
                    if (ent.points.size >= 2) {
                        val path = android.graphics.Path()
                        val (fx, fy) = toPt(ent.points.first())
                        path.moveTo(fx, fy)
                        for (idx in 1 until ent.points.size) {
                            val (px, py) = toPt(ent.points[idx])
                            path.lineTo(px, py)
                        }
                        if (ent.closed) path.close()
                        canvas.drawPath(path, p)
                    }
                }
                is DxfEntity.CircleEntity -> {
                    val (cx, cy) = toPt(ent.center)
                    val rPt = (ent.radius * cmPerUnit * cmToPt).toFloat()
                    canvas.drawCircle(cx, cy, rPt, p)
                }
                is DxfEntity.ArcEntity -> {
                    val (cx, cy) = toPt(ent.center)
                    val rPt = (ent.radius * cmPerUnit * cmToPt).toFloat()
                    val sweep = (ent.endAngleDeg - ent.startAngleDeg).let { diff ->
                        val norm = diff % 360f
                        if (norm <= 0f) norm + 360f else norm
                    }
                    canvas.drawArc(cx - rPt, cy - rPt, cx + rPt, cy + rPt, -ent.endAngleDeg, sweep, false, p)
                }
                is DxfEntity.TextEntity -> {
                    val (tx, ty) = toPt(ent.position)
                    canvas.drawText(ent.text.replace("\n", " "), tx, ty, textPaint)
                }
            }
        }

        pdf.finishPage(page)
        pdf.writeTo(out)
        out.flush()
        pdf.close()
    }
}

private fun distToSegment(p: Pt2D, a: Pt2D, b: Pt2D): Float {
    val vx = b.x - a.x
    val vy = b.y - a.y
    val wx = p.x - a.x
    val wy = p.y - a.y
    val lenSq = vx * vx + vy * vy
    if (lenSq <= 1e-6f) return hypot(wx, wy)
    val t = ((wx * vx + wy * vy) / lenSq).coerceIn(0f, 1f)
    val projX = a.x + t * vx
    val projY = a.y + t * vy
    return hypot(p.x - projX, p.y - projY)
}

private fun polylineTotalLength(points: List<Pt2D>, closed: Boolean): Float {
    if (points.size < 2) return 0f
    var total = 0f
    for (i in 0 until points.size - 1) {
        total += hypot(points[i + 1].x - points[i].x, points[i + 1].y - points[i].y)
    }
    if (closed) {
        total += hypot(points.first().x - points.last().x, points.first().y - points.last().y)
    }
    return total
}

/**
 * 测量线条长度：支持所有 LINE / POLYLINE / ARC / CIRCLE 图元，
 * 点击线条即可计算出长度并在画布与状态栏显示。
 */
private fun findNearestSegment(
    worldPt: Pt2D,
    entities: List<DxfEntity>,
    maxDist: Float
): MeasuredSegmentRef? {
    var bestRef: MeasuredSegmentRef? = null
    var bestDist = maxDist

    for (ent in entities) {
        when (ent) {
            is DxfEntity.LineEntity -> {
                val d = distToSegment(worldPt, ent.start, ent.end)
                if (d < bestDist) {
                    bestDist = d
                    bestRef = MeasuredSegmentRef(
                        entityId = ent.id,
                        segIndex = 0,
                        a = ent.start,
                        b = ent.end,
                        length = hypot(ent.end.x - ent.start.x, ent.end.y - ent.start.y),
                        labelPrefix = "线长 "
                    )
                }
            }
            is DxfEntity.PolylineEntity -> {
                if (ent.points.size >= 2) {
                    var minSegDist = Float.POSITIVE_INFINITY
                    var hitA = ent.points[0]
                    var hitB = ent.points[1]
                    var hitIdx = 0

                    for (i in 0 until ent.points.size - 1) {
                        val a = ent.points[i]
                        val b = ent.points[i + 1]
                        val d = distToSegment(worldPt, a, b)
                        if (d < minSegDist) {
                            minSegDist = d
                            hitA = a
                            hitB = b
                            hitIdx = i
                        }
                    }
                    if (ent.closed) {
                        val a = ent.points.last()
                        val b = ent.points.first()
                        val d = distToSegment(worldPt, a, b)
                        if (d < minSegDist) {
                            minSegDist = d
                            hitA = a
                            hitB = b
                            hitIdx = ent.points.size - 1
                        }
                    }

                    if (minSegDist < bestDist) {
                        bestDist = minSegDist
                        val totalLen = polylineTotalLength(ent.points, ent.closed)
                        bestRef = MeasuredSegmentRef(
                            entityId = ent.id,
                            segIndex = hitIdx,
                            a = hitA,
                            b = hitB,
                            length = if (totalLen > 1e-5f) totalLen else hypot(hitB.x - hitA.x, hitB.y - hitA.y),
                            labelPrefix = if (ent.closed) "周长 " else "线长 "
                        )
                    }
                }
            }
            is DxfEntity.ArcEntity -> {
                val radialDist = abs(hypot(worldPt.x - ent.center.x, worldPt.y - ent.center.y) - ent.radius)
                if (radialDist < bestDist) {
                    bestDist = radialDist
                    val sweepRad = Math.toRadians(
                        (ent.endAngleDeg - ent.startAngleDeg).let { diff ->
                            val norm = diff % 360f
                            if (norm <= 0f) norm + 360f else norm
                        }.toDouble()
                    )
                    val sRad = Math.toRadians(ent.startAngleDeg.toDouble())
                    val eRad = Math.toRadians(ent.endAngleDeg.toDouble())
                    val pStart = Pt2D(
                        (ent.center.x + ent.radius * cos(sRad)).toFloat(),
                        (ent.center.y + ent.radius * sin(sRad)).toFloat()
                    )
                    val pEnd = Pt2D(
                        (ent.center.x + ent.radius * cos(eRad)).toFloat(),
                        (ent.center.y + ent.radius * sin(eRad)).toFloat()
                    )
                    bestRef = MeasuredSegmentRef(
                        entityId = ent.id,
                        segIndex = 0,
                        a = pStart,
                        b = pEnd,
                        length = (ent.radius * sweepRad).toFloat(),
                        labelPrefix = "弧长 "
                    )
                }
            }
            is DxfEntity.CircleEntity -> {
                val radialDist = abs(hypot(worldPt.x - ent.center.x, worldPt.y - ent.center.y) - ent.radius)
                if (radialDist < bestDist) {
                    bestDist = radialDist
                    val pLeft = Pt2D(ent.center.x - ent.radius, ent.center.y)
                    val pRight = Pt2D(ent.center.x + ent.radius, ent.center.y)
                    bestRef = MeasuredSegmentRef(
                        entityId = ent.id,
                        segIndex = 0,
                        a = pLeft,
                        b = pRight,
                        length = (2.0 * PI * ent.radius).toFloat(),
                        labelPrefix = "周长 "
                    )
                }
            }
            else -> Unit
        }
    }
    return bestRef
}

private fun snapToNearestPoint(
    worldTap: Pt2D,
    entities: List<DxfEntity>,
    snapRadiusWorld: Float
): Pair<Pt2D, Boolean> {
    var bestPt = worldTap
    var bestDist = snapRadiusWorld

    fun consider(pt: Pt2D) {
        val d = hypot(worldTap.x - pt.x, worldTap.y - pt.y)
        if (d < bestDist) {
            bestDist = d
            bestPt = pt
        }
    }

    for (ent in entities) {
        when (ent) {
            is DxfEntity.LineEntity -> {
                consider(ent.start)
                consider(ent.end)
            }
            is DxfEntity.PolylineEntity -> {
                for (pt in ent.points) consider(pt)
                for (cp in ent.controlPoints) consider(cp)
            }
            is DxfEntity.CircleEntity -> {
                consider(ent.center)
            }
            is DxfEntity.ArcEntity -> {
                consider(ent.center)
                val sRad = ent.startAngleDeg * (PI / 180.0).toFloat()
                val eRad = ent.endAngleDeg * (PI / 180.0).toFloat()
                consider(Pt2D(ent.center.x + ent.radius * cos(sRad), ent.center.y + ent.radius * sin(sRad)))
                consider(Pt2D(ent.center.x + ent.radius * cos(eRad), ent.center.y + ent.radius * sin(eRad)))
            }
            is DxfEntity.TextEntity -> Unit
        }
    }

    return bestPt to (bestDist < snapRadiusWorld)
}

private fun formatEntityDetail(entity: DxfEntity, unit: LengthUnit): String = when (entity) {
    is DxfEntity.LineEntity -> {
        val len = hypot(entity.end.x - entity.start.x, entity.end.y - entity.start.y)
        String.format(Locale.US, "LINE | 图层: %s | 长度: %.2f %s", entity.layer, len, unit.label)
    }
    is DxfEntity.PolylineEntity -> {
        val len = polylineTotalLength(entity.points, entity.closed)
        String.format(
            Locale.US,
            "POLYLINE | 图层: %s | 长度: %.2f %s | %s",
            entity.layer,
            len,
            unit.label,
            if (entity.closed) "闭合" else "开放"
        )
    }
    is DxfEntity.CircleEntity -> {
        String.format(Locale.US, "CIRCLE | 图层: %s | 半径: %.2f %s", entity.layer, entity.radius, unit.label)
    }
    is DxfEntity.ArcEntity -> {
        String.format(
            Locale.US,
            "ARC | 图层: %s | 半径: %.2f %s | %.1f°~%.1f°",
            entity.layer,
            entity.radius,
            unit.label,
            entity.startAngleDeg,
            entity.endAngleDeg
        )
    }
    is DxfEntity.TextEntity -> {
        "TEXT | 图层: ${entity.layer} | 内容: ${entity.text.replace("\n", " ")}"
    }
}

private fun resolveDisplayName(context: Context, uri: Uri): String {
    var result: String? = null
    if (uri.scheme == "content") {
        val cursor: Cursor? = try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        } catch (_: Exception) {
            null
        }
        cursor?.use {
            if (it.moveToFirst()) {
                val idx = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) result = it.getString(idx)
            }
        }
    }
    if (result.isNullOrBlank()) {
        result = uri.lastPathSegment
    }
    val rawName = result ?: "pattern"
    return rawName.substringBeforeLast('.').ifBlank { "pattern" }
}

private fun isZipBytesOrUri(context: Context, uri: Uri, bytes: ByteArray): Boolean {
    val name = resolveDisplayName(context, uri).lowercase(Locale.ROOT)
    val lastSeg = (uri.lastPathSegment ?: "").lowercase(Locale.ROOT)
    val hasZipSig = bytes.size >= 4 &&
        bytes[0] == 'P'.code.toByte() &&
        bytes[1] == 'K'.code.toByte() &&
        (bytes[2] == 0x03.toByte() || bytes[2] == 0x05.toByte())
    return hasZipSig || name.endsWith(".zip") || lastSeg.endsWith(".zip")
}

@Composable
fun CadCanvasView(
    model: DxfModel?,
    selectedId: Int,
    onSelectEntity: (Int) -> Unit,
    showTexts: Boolean,
    activeTool: CanvasTool,
    activeDrawColor: Color,
    measureStart: Pt2D?,
    measureEnd: Pt2D?,
    measuredSegment: MeasuredSegmentRef?,
    unitLabel: String,
    onMeasurePoint: (Pt2D, Boolean) -> Unit,
    onMeasureSegmentClick: (MeasuredSegmentRef) -> Unit,
    drawPoints: List<Pt2D>,
    onDrawPoint: (Pt2D, Boolean) -> Unit,
    onEditDragStart: () -> Unit,
    onEditControlMove: (Int, Pt2D) -> Unit,
    snappedPoint: Pt2D?,
    fitCounter: Int,
    modifier: Modifier = Modifier
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var canvasSize by remember { mutableStateOf(Size.Zero) }
    var activeControlIdx by remember { mutableStateOf<Int?>(null) }

    val latestModel by rememberUpdatedState(model)
    val latestScale by rememberUpdatedState(scale)
    val latestPan by rememberUpdatedState(pan)
    val latestSelectedId by rememberUpdatedState(selectedId)
    val latestActiveTool by rememberUpdatedState(activeTool)
    val latestActiveControlIdx by rememberUpdatedState(activeControlIdx)
    val latestOnEditDragStart by rememberUpdatedState(onEditDragStart)
    val latestOnEditControlMove by rememberUpdatedState(onEditControlMove)

    val dashedEffect = remember { PathEffect.dashPathEffect(floatArrayOf(16f, 10f), 0f) }
    val shadowEffect = remember { PathEffect.dashPathEffect(floatArrayOf(10f, 6f), 0f) }

    val fixedTextPaint = remember {
        Paint().apply {
            isAntiAlias = true
            textSize = 30f
            color = android.graphics.Color.parseColor("#FDE68A")
        }
    }
    val measureLabelPaint = remember {
        Paint().apply {
            isAntiAlias = true
            textSize = 32f
            isFakeBoldText = true
            color = android.graphics.Color.parseColor("#34D399")
        }
    }

    fun fitToScreen(m: DxfModel, size: Size) {
        if (size.width <= 0f || size.height <= 0f) return
        val b = computeBounds(m.entities, includeTexts = false)
        val spanX = max(b[2] - b[0], 1e-3f)
        val spanY = max(b[3] - b[1], 1e-3f)
        val targetScale = min(size.width / spanX, size.height / spanY) * 0.90f
        val cx = (b[0] + b[2]) * 0.5f
        val cy = (b[1] + b[3]) * 0.5f
        scale = targetScale
        pan = Offset(
            x = size.width * 0.5f - cx * targetScale,
            y = size.height * 0.5f + cy * targetScale
        )
    }

    LaunchedEffect(fitCounter) {
        if (fitCounter <= 0) return@LaunchedEffect
        val currentModel = model ?: return@LaunchedEffect
        if (canvasSize.width > 0f && canvasSize.height > 0f) {
            fitToScreen(currentModel, canvasSize)
        }
    }

    fun worldToScreen(pt: Pt2D): Offset = Offset(
        x = pt.x * scale + pan.x,
        y = -pt.y * scale + pan.y
    )

    fun screenToWorld(pos: Offset, curScale: Float = scale, curPan: Offset = pan): Pt2D = Pt2D(
        x = (pos.x - curPan.x) / curScale,
        y = -(pos.y - curPan.y) / curScale
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF0B1120))
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val curTool = latestActiveTool
                    val curModel = latestModel
                    val curSelectedId = latestSelectedId

                    var draggingHandle = false
                    if (curTool == CanvasTool.EDIT_SHAPE && curModel != null) {
                        val selectedPoly = curModel.entities.firstOrNull {
                            it.id == curSelectedId && it is DxfEntity.PolylineEntity
                        } as? DxfEntity.PolylineEntity

                        if (selectedPoly != null) {
                            val handles = if (selectedPoly.controlPoints.isNotEmpty()) {
                                selectedPoly.controlPoints
                            } else {
                                selectedPoly.points
                            }
                            val downWorld = screenToWorld(down.position, latestScale, latestPan)
                            val handleRadiusWorld = 64f / max(latestScale, 1e-4f)
                            var bestIdx = -1
                            var bestD = handleRadiusWorld
                            handles.forEachIndexed { idx, hp ->
                                val d = hypot(downWorld.x - hp.x, downWorld.y - hp.y)
                                if (d < bestD) {
                                    bestD = d
                                    bestIdx = idx
                                }
                            }
                            if (bestIdx >= 0) {
                                draggingHandle = true
                                activeControlIdx = bestIdx
                                latestOnEditDragStart()
                                down.consume()
                            }
                        }
                    }

                    if (!draggingHandle) {
                        var pastTouchSlop = false
                        val touchSlop = viewConfiguration.touchSlop
                        do {
                            val event = awaitPointerEvent()
                            if (event.changes.any { it.isConsumed }) break
                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()
                            val centroid = event.calculateCentroid(useCurrent = true)
                            if (!pastTouchSlop) {
                                if (abs(1f - zoomChange) * 100f > 1f ||
                                    event.calculateCentroidSize(useCurrent = false) > touchSlop ||
                                    panChange.getDistance() > touchSlop
                                ) {
                                    pastTouchSlop = true
                                }
                            }
                            if (pastTouchSlop && centroid != Offset.Unspecified) {
                                val oldScale = scale
                                val newScale = (oldScale * zoomChange).coerceIn(0.0005f, 2000f)
                                val ratio = newScale / oldScale
                                pan = centroid - (centroid - pan) * ratio + panChange
                                scale = newScale
                                event.changes.forEach { change ->
                                    if (change.position != change.previousPosition || zoomChange != 1f) {
                                        change.consume()
                                    }
                                }
                            }
                        } while (event.changes.any { it.pressed })
                        return@awaitEachGesture
                    }

                    do {
                        val event = awaitPointerEvent()
                        val ch = event.changes.firstOrNull()
                        if (ch != null && ch.pressed) {
                            val idx = latestActiveControlIdx
                            if (idx != null) {
                                val worldPt = screenToWorld(ch.position, latestScale, latestPan)
                                latestOnEditControlMove(idx, worldPt)
                            }
                            ch.consume()
                        }
                    } while (event.changes.any { it.pressed })
                    activeControlIdx = null
                }
            }
            .pointerInput(model, scale, pan, activeTool, showTexts, drawPoints, measureStart, measureEnd, measuredSegment) {
                detectTapGestures { tapPos ->
                    val currentModel = model ?: return@detectTapGestures
                    val worldTap = screenToWorld(tapPos)
                    val snapRadiusWorld = 44f / max(scale, 1e-4f)
                    val hitToleranceWorld = 48f / max(scale, 1e-4f)

                    if (activeTool == CanvasTool.MEASURE) {
                        val (snapped, hitSnap) = snapToNearestPoint(worldTap, currentModel.entities, snapRadiusWorld)
                        val waitingSecondPoint = measureStart != null && measureEnd == null
                        if (waitingSecondPoint) {
                            onMeasurePoint(snapped, hitSnap)
                            return@detectTapGestures
                        }
                        val segHit = findNearestSegment(worldTap, currentModel.entities, hitToleranceWorld)
                        if (segHit != null) {
                            onMeasureSegmentClick(segHit)
                            return@detectTapGestures
                        }
                        onMeasurePoint(snapped, hitSnap)
                        return@detectTapGestures
                    }

                    if (activeTool == CanvasTool.DRAW_LINE || activeTool == CanvasTool.DRAW_ARC) {
                        val (snapped, hitSnap) = snapToNearestPoint(worldTap, currentModel.entities, snapRadiusWorld)
                        onDrawPoint(snapped, hitSnap)
                        return@detectTapGestures
                    }

                    var bestId = -1
                    var bestDist = hitToleranceWorld

                    for (ent in currentModel.entities) {
                        if (ent is DxfEntity.TextEntity && !showTexts) continue
                        val d = when (ent) {
                            is DxfEntity.LineEntity -> distToSegment(worldTap, ent.start, ent.end)
                            is DxfEntity.PolylineEntity -> {
                                if (ent.points.size < 2) {
                                    Float.POSITIVE_INFINITY
                                } else {
                                    var minSegDist = Float.POSITIVE_INFINITY
                                    for (i in 0 until ent.points.size - 1) {
                                        minSegDist = min(
                                            minSegDist,
                                            distToSegment(worldTap, ent.points[i], ent.points[i + 1])
                                        )
                                    }
                                    if (ent.closed) {
                                        minSegDist = min(
                                            minSegDist,
                                            distToSegment(worldTap, ent.points.last(), ent.points.first())
                                        )
                                    }
                                    minSegDist
                                }
                            }
                            is DxfEntity.CircleEntity -> {
                                abs(hypot(worldTap.x - ent.center.x, worldTap.y - ent.center.y) - ent.radius)
                            }
                            is DxfEntity.ArcEntity -> {
                                abs(hypot(worldTap.x - ent.center.x, worldTap.y - ent.center.y) - ent.radius)
                            }
                            is DxfEntity.TextEntity -> {
                                hypot(worldTap.x - ent.position.x, worldTap.y - ent.position.y)
                            }
                        }

                        if (d < bestDist) {
                            bestDist = d
                            bestId = ent.id
                        }
                    }

                    onSelectEntity(bestId)
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val firstSize = canvasSize == Size.Zero
            if (canvasSize != size) {
                canvasSize = size
                if (firstSize && model != null) {
                    fitToScreen(model, size)
                }
            }

            val axisColor = Color(0xFF1E293B)
            drawLine(
                color = axisColor,
                start = Offset(0f, size.height * 0.5f),
                end = Offset(size.width, size.height * 0.5f),
                strokeWidth = 1f
            )
            drawLine(
                color = axisColor,
                start = Offset(size.width * 0.5f, 0f),
                end = Offset(size.width * 0.5f, size.height),
                strokeWidth = 1f
            )

            val currentModel = model ?: return@Canvas
            val nativeCanvas = drawContext.canvas.nativeCanvas

            for (ent in currentModel.entities) {
                val isSelected = ent.id == selectedId
                val isMeasured = measuredSegment?.entityId == ent.id
                val customColor = ent.colorArgb?.let { Color(it) }

                val strokeColor = when {
                    isMeasured -> Color(0xFF34D399)
                    customColor != null -> customColor
                    isSelected -> Color(0xFFFACC15)
                    else -> Color(0xFF38BDF8)
                }
                val strokeWidth = if (isSelected || isMeasured) 5f else if (customColor != null) 3.2f else 2.2f
                val effect: PathEffect? = if (!isSelected && !isMeasured && ent.isInternal && customColor == null) dashedEffect else null

                if (ent is DxfEntity.PolylineEntity && ent.showShadow && ent.shadowPoints.size >= 2) {
                    val sPath = Path()
                    val sFirst = worldToScreen(ent.shadowPoints.first())
                    sPath.moveTo(sFirst.x, sFirst.y)
                    for (i in 1 until ent.shadowPoints.size) {
                        val sPt = worldToScreen(ent.shadowPoints[i])
                        sPath.lineTo(sPt.x, sPt.y)
                    }
                    if (ent.closed) sPath.close()
                    drawPath(
                        path = sPath,
                        color = Color(0x80C084FC),
                        style = Stroke(
                            width = 2.4f,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                            pathEffect = shadowEffect
                        )
                    )
                }

                if (ent is DxfEntity.LineEntity) {
                    val p1 = worldToScreen(ent.start)
                    val p2 = worldToScreen(ent.end)
                    drawLine(
                        color = strokeColor,
                        start = p1,
                        end = p2,
                        strokeWidth = strokeWidth,
                        cap = StrokeCap.Round,
                        pathEffect = effect
                    )
                    if (isSelected) {
                        drawCircle(color = Color(0xFFFB923C), radius = 7f, center = p1)
                        drawCircle(color = Color(0xFFFB923C), radius = 7f, center = p2)
                    }
                } else if (ent is DxfEntity.PolylineEntity) {
                    if (ent.points.size >= 2) {
                        val path = Path()
                        val firstPt = worldToScreen(ent.points.first())
                        path.moveTo(firstPt.x, firstPt.y)
                        for (i in 1 until ent.points.size) {
                            val pt = worldToScreen(ent.points[i])
                            path.lineTo(pt.x, pt.y)
                        }
                        if (ent.closed) path.close()
                        drawPath(
                            path = path,
                            color = strokeColor,
                            style = Stroke(
                                width = strokeWidth,
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round,
                                pathEffect = effect
                            )
                        )
                    }
                    if (isSelected && activeTool == CanvasTool.EDIT_SHAPE) {
                        val handles = if (ent.controlPoints.isNotEmpty()) ent.controlPoints else ent.points
                        handles.forEachIndexed { idx, hp ->
                            val sp = worldToScreen(hp)
                            val isAct = idx == activeControlIdx
                            drawCircle(
                                color = if (isAct) Color(0xFF38BDF8) else Color(0xFFFACC15),
                                radius = if (isAct) 15f else 12f,
                                center = sp
                            )
                            drawCircle(
                                color = Color(0xFF0F172A),
                                radius = if (isAct) 6.5f else 5f,
                                center = sp
                            )
                        }
                    }
                } else if (ent is DxfEntity.CircleEntity) {
                    val c = worldToScreen(ent.center)
                    val rPx = max(ent.radius * scale, 1.5f)
                    drawCircle(
                        color = strokeColor,
                        radius = rPx,
                        center = c,
                        style = Stroke(width = strokeWidth, pathEffect = effect)
                    )
                } else if (ent is DxfEntity.ArcEntity) {
                    val c = worldToScreen(ent.center)
                    val rPx = max(ent.radius * scale, 1.5f)
                    val sweep = (ent.endAngleDeg - ent.startAngleDeg).let { diff ->
                        val norm = diff % 360f
                        if (norm <= 0f) norm + 360f else norm
                    }
                    drawArc(
                        color = strokeColor,
                        startAngle = -ent.endAngleDeg,
                        sweepAngle = sweep,
                        useCenter = false,
                        topLeft = Offset(c.x - rPx, c.y - rPx),
                        size = Size(rPx * 2f, rPx * 2f),
                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round, pathEffect = effect)
                    )
                } else if (ent is DxfEntity.TextEntity) {
                    if (showTexts) {
                        val posPx = worldToScreen(ent.position)
                        fixedTextPaint.textSize = 30f
                        fixedTextPaint.color = if (isSelected) {
                            android.graphics.Color.parseColor("#FACC15")
                        } else {
                            android.graphics.Color.parseColor("#FDE68A")
                        }
                        val linesOfText = ent.text.split("\n")
                        linesOfText.forEachIndexed { idx, line ->
                            nativeCanvas.drawText(line, posPx.x, posPx.y + idx * 36f, fixedTextPaint)
                        }
                    }
                }
            }

            if (measuredSegment != null) {
                val sa = worldToScreen(measuredSegment.a)
                val sb = worldToScreen(measuredSegment.b)
                drawCircle(color = Color(0xFF34D399), radius = 9f, center = sa)
                drawCircle(color = Color(0xFF34D399), radius = 9f, center = sb)
                val midX = ((sa.x + sb.x) * 0.5f + 14f).coerceIn(16f, max(size.width - 240f, 16f))
                val midY = ((sa.y + sb.y) * 0.5f - 14f).coerceIn(48f, max(size.height - 24f, 48f))
                nativeCanvas.drawText(
                    String.format(Locale.US, "%s%.2f %s", measuredSegment.labelPrefix, measuredSegment.length, unitLabel),
                    midX,
                    midY,
                    measureLabelPaint
                )
            }

            if (measureStart != null) {
                val p1 = worldToScreen(measureStart)
                drawCircle(color = Color(0xFF34D399), radius = 10f, center = p1)
                if (measureEnd != null) {
                    val p2 = worldToScreen(measureEnd)
                    drawLine(
                        color = Color(0xFF34D399),
                        start = p1,
                        end = p2,
                        strokeWidth = 4f,
                        cap = StrokeCap.Round
                    )
                    drawCircle(color = Color(0xFF34D399), radius = 10f, center = p2)
                    val dist = hypot(measureEnd.x - measureStart.x, measureEnd.y - measureStart.y)
                    val midX = ((p1.x + p2.x) * 0.5f + 14f).coerceIn(16f, max(size.width - 240f, 16f))
                    val midY = ((p1.y + p2.y) * 0.5f - 14f).coerceIn(48f, max(size.height - 24f, 48f))
                    nativeCanvas.drawText(
                        String.format(Locale.US, "%.2f %s", dist, unitLabel),
                        midX,
                        midY,
                        measureLabelPaint
                    )
                }
            }

            if (drawPoints.isNotEmpty()) {
                if (activeTool == CanvasTool.DRAW_LINE && drawPoints.size >= 2) {
                    val path = Path()
                    val f = worldToScreen(drawPoints.first())
                    path.moveTo(f.x, f.y)
                    for (i in 1 until drawPoints.size) {
                        val sp = worldToScreen(drawPoints[i])
                        path.lineTo(sp.x, sp.y)
                    }
                    drawPath(
                        path = path,
                        color = activeDrawColor,
                        style = Stroke(width = 3f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                } else if (activeTool == CanvasTool.DRAW_ARC && drawPoints.size >= 3) {
                    val previewArc = buildMultiPointArcPolyline(
                        id = -999,
                        layer = "PREVIEW",
                        pts = drawPoints,
                        colorArgb = activeDrawColor.toArgb(),
                        dxfColorIndex = null
                    )
                    if (previewArc != null && previewArc.points.size >= 2) {
                        val path = Path()
                        val f = worldToScreen(previewArc.points.first())
                        path.moveTo(f.x, f.y)
                        for (i in 1 until previewArc.points.size) {
                            val sp = worldToScreen(previewArc.points[i])
                            path.lineTo(sp.x, sp.y)
                        }
                        drawPath(
                            path = path,
                            color = activeDrawColor,
                            style = Stroke(width = 3f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )
                    }
                }
                for (pt in drawPoints) {
                    drawCircle(color = activeDrawColor, radius = 8f, center = worldToScreen(pt))
                }
            }

            if (snappedPoint != null) {
                val sp = worldToScreen(snappedPoint)
                drawCircle(
                    color = Color(0xFF22D3EE),
                    radius = 15f,
                    center = sp,
                    style = Stroke(width = 3f)
                )
            }
        }
    }
}

@Composable
private fun FloatingToolButton(
    label: String,
    active: Boolean,
    activeColor: Color,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(10.dp),
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (active) activeColor else Color(0xCC1E293B),
            contentColor = Color.White,
            disabledContainerColor = Color(0x881E293B),
            disabledContentColor = Color(0xFF64748B)
        ),
        modifier = Modifier
            .width(52.dp)
            .height(36.dp)
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            maxLines = 1,
            softWrap = false
        )
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        val incomingUri: Uri? = intent?.data

        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    var model by remember { mutableStateOf<DxfModel?>(null) }
                    var zipSession by remember { mutableStateOf<ZipArchiveSession?>(null) }
                    var undoStack by remember { mutableStateOf<List<DxfModel>>(emptyList()) }
                    var redoStack by remember { mutableStateOf<List<DxfModel>>(emptyList()) }
                    var nextEntityId by remember { mutableIntStateOf(100000) }
                    var currentBaseFileName by remember { mutableStateOf("pattern") }

                    var selectedId by remember { mutableIntStateOf(-1) }
                    var fitCounter by remember { mutableIntStateOf(0) }
                    var statusText by remember { mutableStateOf("请选择 DXF 或 Gerber ZIP 文件") }
                    var currentUnit by remember { mutableStateOf(LengthUnit.CM) }
                    var pendingOpenUnit by remember { mutableStateOf(LengthUnit.CM) }
                    var showDxfUnitDialog by remember { mutableStateOf(false) }
                    var pendingDxfUri by remember { mutableStateOf<Uri?>(null) }
                    var saveAsMenuExpanded by remember { mutableStateOf(false) }

                    var activeColorPreset by remember { mutableStateOf(DrawColorPreset.RED) }
                    var showTexts by remember { mutableStateOf(false) }
                    var activeTool by remember { mutableStateOf(CanvasTool.SELECT) }
                    var measureStart by remember { mutableStateOf<Pt2D?>(null) }
                    var measureEnd by remember { mutableStateOf<Pt2D?>(null) }
                    var measuredSegment by remember { mutableStateOf<MeasuredSegmentRef?>(null) }
                    var drawPoints by remember { mutableStateOf<List<Pt2D>>(emptyList()) }
                    var snappedPoint by remember { mutableStateOf<Pt2D?>(null) }

                    var shadowToggleEnabled by remember { mutableStateOf(true) }

                    fun commitModelChange(nextModel: DxfModel) {
                        val current = model ?: return
                        undoStack = undoStack + current
                        redoStack = emptyList()
                        model = nextModel
                    }

                    fun finishCurrentDrawing() {
                        val current = model ?: return
                        val defaultZipEntry = zipSession?.entries?.firstOrNull { it.parsedAsText }?.name
                        if (activeTool == CanvasTool.DRAW_LINE && drawPoints.size >= 2) {
                            val newPoly = DxfEntity.PolylineEntity(
                                id = nextEntityId++,
                                layer = "CUSTOM_LINE",
                                points = drawPoints,
                                closed = false,
                                isInternal = false,
                                colorArgb = activeColorPreset.color.toArgb(),
                                dxfColorIndex = activeColorPreset.dxfColorIndex,
                                controlPoints = drawPoints,
                                isSmoothArc = false,
                                sourceZipEntry = defaultZipEntry
                            )
                            commitModelChange(current.copy(entities = current.entities + newPoly))
                            selectedId = newPoly.id
                            statusText = "已添加折线(${drawPoints.size}点)"
                        } else if (activeTool == CanvasTool.DRAW_ARC && drawPoints.size >= 3) {
                            val arcPoly = buildMultiPointArcPolyline(
                                id = nextEntityId++,
                                layer = "CUSTOM_ARC",
                                pts = drawPoints,
                                colorArgb = activeColorPreset.color.toArgb(),
                                dxfColorIndex = activeColorPreset.dxfColorIndex,
                                sourceZipEntry = defaultZipEntry
                            )
                            if (arcPoly != null) {
                                commitModelChange(current.copy(entities = current.entities + arcPoly))
                                selectedId = arcPoly.id
                                statusText = "已添加弧线(${drawPoints.size}点)"
                            } else {
                                statusText = "无法生成弧线"
                            }
                        }
                        drawPoints = emptyList()
                        snappedPoint = null
                    }

                    fun applyParsedModel(
                        rawParsed: DxfModel,
                        isZip: Boolean,
                        sourceUnit: LengthUnit?
                    ) {
                        val ratio = if (sourceUnit != null) {
                            sourceUnit.cmFactor / currentUnit.cmFactor
                        } else {
                            1f
                        }
                        val parsed = scaleModel(rawParsed, ratio)
                        model = parsed
                        undoStack = emptyList()
                        redoStack = emptyList()
                        selectedId = -1
                        measureStart = null
                        measureEnd = null
                        measuredSegment = null
                        drawPoints = emptyList()
                        snappedPoint = null
                        fitCounter++
                        val textCount = parsed.entities.count { it is DxfEntity.TextEntity }
                        statusText = when {
                            parsed.isBinaryDxf -> "二进制 DXF 暂不支持"
                            parsed.entities.isEmpty() -> "未解析出图元 (0 个)"
                            isZip -> {
                                val activeEntries = zipSession?.parsedEntryCount ?: 0
                                val totalEntries = zipSession?.entries?.size ?: 0
                                "Gerber ZIP($activeEntries/$totalEntries 条目) | 裁片/图元: ${parsed.entities.size}"
                            }
                            else -> "DXF(${sourceUnit?.label ?: currentUnit.label}) -> ${currentUnit.label} | 图元: ${parsed.entities.size} (文字: $textCount)"
                        }
                    }

                    fun loadDxfUri(uri: Uri, sourceUnit: LengthUnit?) {
                        try {
                            currentBaseFileName = resolveDisplayName(this@MainActivity, uri)
                            contentResolver.openInputStream(uri)?.use { stream ->
                                val rawBytes = DxfParser.readAllBytes(stream)
                                val isZip = isZipBytesOrUri(this@MainActivity, uri, rawBytes)
                                val rawParsed = if (isZip) {
                                    val (zipModel, updatedId, session) = DxfParser.parseZipArchiveWithSession(
                                        ByteArrayInputStream(rawBytes),
                                        startId = nextEntityId
                                    )
                                    nextEntityId = updatedId
                                    zipSession = session
                                    zipModel
                                } else {
                                    zipSession = null
                                    DxfParser.parseBytes(rawBytes, startId = 1).first
                                }
                                applyParsedModel(rawParsed, isZip = isZip, sourceUnit = if (isZip) null else sourceUnit)
                            } ?: run {
                                statusText = "无法读取该文件"
                            }
                        } catch (e: Exception) {
                            statusText = "打开失败: ${e.message ?: "读取异常"}"
                        }
                    }

                    val saveGerberZipLauncher = rememberLauncherForActivityResult(
                        contract = ActivityResultContracts.CreateDocument("application/zip")
                    ) { uri: Uri? ->
                        val current = model ?: return@rememberLauncherForActivityResult
                        if (uri != null) {
                            try {
                                contentResolver.openOutputStream(uri)?.use { out ->
                                    DxfParser.exportGerberZip(zipSession, current, out)
                                }
                                statusText = "已另存GERBER ZIP（未覆盖原文件）"
                            } catch (e: Exception) {
                                statusText = "另存GERBER失败: ${e.message ?: ""}"
                            }
                        }
                    }

                    val saveDxfLauncher = rememberLauncherForActivityResult(
                        contract = ActivityResultContracts.CreateDocument("application/dxf")
                    ) { uri: Uri? ->
                        val current = model ?: return@rememberLauncherForActivityResult
                        if (uri != null) {
                            try {
                                contentResolver.openOutputStream(uri)?.use { out ->
                                    DxfParser.exportDxf(current, out)
                                }
                                statusText = "已另存DXF（未覆盖原文件）"
                            } catch (e: Exception) {
                                statusText = "另存DXF失败: ${e.message ?: ""}"
                            }
                        }
                    }

                    val savePdfLauncher = rememberLauncherForActivityResult(
                        contract = ActivityResultContracts.CreateDocument("application/pdf")
                    ) { uri: Uri? ->
                        val current = model ?: return@rememberLauncherForActivityResult
                        if (uri != null) {
                            try {
                                contentResolver.openOutputStream(uri)?.use { out ->
                                    DxfParser.exportScaleOnePdf(current, currentUnit, out)
                                }
                                statusText = "已另存1:1PDF（未覆盖原文件）"
                            } catch (e: Exception) {
                                statusText = "另存1:1PDF失败: ${e.message ?: ""}"
                            }
                        }
                    }

                    val picker = rememberLauncherForActivityResult(
                        contract = ActivityResultContracts.OpenDocument()
                    ) { uri: Uri? ->
                        if (uri != null) {
                            try {
                                contentResolver.takePersistableUriPermission(
                                    uri,
                                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                                )
                            } catch (_: SecurityException) {
                            }
                            val nameLower = resolveDisplayName(this@MainActivity, uri).lowercase(Locale.ROOT)
                            val segLower = (uri.lastPathSegment ?: "").lowercase(Locale.ROOT)
                            val isZipByName = nameLower.endsWith(".zip") || segLower.endsWith(".zip")
                            if (isZipByName) {
                                loadDxfUri(uri, sourceUnit = null)
                            } else {
                                pendingDxfUri = uri
                                pendingOpenUnit = currentUnit
                                showDxfUnitDialog = true
                            }
                        }
                    }

                    LaunchedEffect(incomingUri) {
                        if (incomingUri != null) {
                            val nameLower = resolveDisplayName(this@MainActivity, incomingUri).lowercase(Locale.ROOT)
                            val segLower = (incomingUri.lastPathSegment ?: "").lowercase(Locale.ROOT)
                            if (nameLower.endsWith(".zip") || segLower.endsWith(".zip")) {
                                loadDxfUri(incomingUri, sourceUnit = null)
                            } else {
                                pendingDxfUri = incomingUri
                                pendingOpenUnit = currentUnit
                                showDxfUnitDialog = true
                            }
                        }
                    }

                    if (showDxfUnitDialog) {
                        AlertDialog(
                            onDismissRequest = {
                                showDxfUnitDialog = false
                                pendingDxfUri = null
                            },
                            title = { Text("选择 DXF 原始单位", fontSize = 16.sp) },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        "请选择 DXF 文件使用的长度单位（cm 或 inch）：",
                                        fontSize = 13.sp
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        listOf(LengthUnit.CM, LengthUnit.INCH).forEach { u ->
                                            val selected = pendingOpenUnit == u
                                            Button(
                                                onClick = { pendingOpenUnit = u },
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = if (selected) Color(0xFF0284C7) else Color(0xFF334155)
                                                )
                                            ) {
                                                Text(u.label, fontSize = 13.sp)
                                            }
                                        }
                                    }
                                }
                            },
                            confirmButton = {
                                TextButton(
                                    onClick = {
                                        val chosen = pendingOpenUnit
                                        val uriToOpen = pendingDxfUri
                                        showDxfUnitDialog = false
                                        pendingDxfUri = null
                                        if (uriToOpen != null) {
                                            loadDxfUri(uriToOpen, chosen)
                                        }
                                    }
                                ) {
                                    Text("确定")
                                }
                            },
                            dismissButton = {
                                TextButton(
                                    onClick = {
                                        showDxfUnitDialog = false
                                        pendingDxfUri = null
                                    }
                                ) {
                                    Text("取消")
                                }
                            }
                        )
                    }

                    val selectedEntity = remember(model, selectedId) {
                        model?.entities?.firstOrNull { it.id == selectedId }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color(0xFF0F172A))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color(0xFF1E293B))
                                .statusBarsPadding()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Button(
                                onClick = { picker.launch(arrayOf("*/*")) }
                            ) {
                                Text("打开", fontSize = 12.sp, maxLines = 1, softWrap = false)
                            }
                            Button(
                                onClick = {
                                    val prevUnit = currentUnit
                                    val nextUnit = prevUnit.next()
                                    currentUnit = nextUnit
                                    val current = model
                                    if (current != null) {
                                        val ratio = prevUnit.cmFactor / nextUnit.cmFactor
                                        model = scaleModel(current, ratio)
                                        fitCounter++
                                        statusText = "单位: ${nextUnit.label}（已居中）"
                                    } else {
                                        statusText = "单位: ${nextUnit.label}"
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF334155))
                            ) {
                                Text("单位:${currentUnit.label}", fontSize = 12.sp, maxLines = 1, softWrap = false)
                            }
                            Button(
                                onClick = {
                                    if (model != null) {
                                        fitCounter++
                                        statusText = "已最大化居中"
                                    }
                                }
                            ) {
                                Text("居中", fontSize = 12.sp, maxLines = 1, softWrap = false)
                            }
                            Box {
                                Button(
                                    onClick = {
                                        if (model != null) {
                                            saveAsMenuExpanded = true
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7))
                                ) {
                                    Text("另存", fontSize = 12.sp, maxLines = 1, softWrap = false)
                                }
                                DropdownMenu(
                                    expanded = saveAsMenuExpanded,
                                    onDismissRequest = { saveAsMenuExpanded = false }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("另存DXF", fontSize = 13.sp) },
                                        onClick = {
                                            saveAsMenuExpanded = false
                                            if (model != null) {
                                                saveDxfLauncher.launch("${currentBaseFileName}_saveas.dxf")
                                            }
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("另存GERBER", fontSize = 13.sp) },
                                        onClick = {
                                            saveAsMenuExpanded = false
                                            if (model != null) {
                                                saveGerberZipLauncher.launch("${currentBaseFileName}_saveas.zip")
                                            }
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("另存1:1PDF", fontSize = 13.sp) },
                                        onClick = {
                                            saveAsMenuExpanded = false
                                            if (model != null) {
                                                savePdfLauncher.launch("${currentBaseFileName}_1to1.pdf")
                                            }
                                        }
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color(0xFF172033))
                                .padding(horizontal = 12.dp, vertical = 5.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = statusText,
                                color = Color.White,
                                fontSize = 12.sp
                            )
                            if (selectedEntity != null && activeTool == CanvasTool.SELECT) {
                                Text(
                                    text = formatEntityDetail(selectedEntity, currentUnit),
                                    color = Color(0xFFFACC15),
                                    fontSize = 12.sp
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .navigationBarsPadding()
                        ) {
                            CadCanvasView(
                                model = model,
                                selectedId = selectedId,
                                onSelectEntity = { id ->
                                    selectedId = id
                                    val hit = model?.entities?.firstOrNull { it.id == id }
                                    if (hit != null) {
                                        statusText = "选中 #${hit.id} (${hit.layer})"
                                    }
                                },
                                showTexts = showTexts,
                                activeTool = activeTool,
                                activeDrawColor = activeColorPreset.color,
                                measureStart = measureStart,
                                measureEnd = measureEnd,
                                measuredSegment = measuredSegment,
                                unitLabel = currentUnit.label,
                                onMeasureSegmentClick = { segHit ->
                                    val cur = measuredSegment
                                    if (cur != null && cur.entityId == segHit.entityId && cur.segIndex == segHit.segIndex) {
                                        measuredSegment = null
                                        statusText = "已取消该线条长度显示"
                                    } else {
                                        measuredSegment = segHit
                                        measureStart = null
                                        measureEnd = null
                                        statusText = String.format(
                                            Locale.US,
                                            "%s%.2f %s（再点同一线取消）",
                                            segHit.labelPrefix,
                                            segHit.length,
                                            currentUnit.label
                                        )
                                    }
                                },
                                onMeasurePoint = { pt, hitSnap ->
                                    snappedPoint = if (hitSnap) pt else null
                                    measuredSegment = null
                                    if (measureStart == null || measureEnd != null) {
                                        measureStart = pt
                                        measureEnd = null
                                        statusText = if (hitSnap) "第1点已定[吸附]，请点第2点" else "第1点已定，请点第2点"
                                    } else {
                                        measureEnd = pt
                                        val dist = hypot(pt.x - measureStart!!.x, pt.y - measureStart!!.y)
                                        statusText = String.format(
                                            Locale.US,
                                            "两点距离: %.2f %s%s（点新位置重测）",
                                            dist,
                                            currentUnit.label,
                                            if (hitSnap) "[吸附]" else ""
                                        )
                                    }
                                },
                                drawPoints = drawPoints,
                                onDrawPoint = { pt, hitSnap ->
                                    snappedPoint = if (hitSnap) pt else null
                                    if (model == null) return@CadCanvasView
                                    if (activeTool == CanvasTool.DRAW_LINE) {
                                        val nextPts = drawPoints + pt
                                        drawPoints = nextPts
                                        statusText = "折线已点 ${nextPts.size} 点(点完成/切工具生成)"
                                    } else if (activeTool == CanvasTool.DRAW_ARC) {
                                        val nextPts = drawPoints + pt
                                        drawPoints = nextPts
                                        statusText = if (nextPts.size < 3) {
                                            "弧线第 ${nextPts.size} 点(至少3点)"
                                        } else {
                                            "弧线已点 ${nextPts.size} 点(点完成/切工具生成)"
                                        }
                                    }
                                },
                                onEditDragStart = {
                                    val current = model ?: return@CadCanvasView
                                    val updatedEntities = current.entities.map { ent ->
                                        if (ent.id == selectedId && ent is DxfEntity.PolylineEntity) {
                                            val baseCtrl = if (ent.controlPoints.isNotEmpty()) {
                                                ent.controlPoints.toList()
                                            } else {
                                                ent.points.toList()
                                            }
                                            if (ent.shadowPoints.isEmpty()) {
                                                ent.copy(
                                                    controlPoints = baseCtrl,
                                                    shadowControlPoints = baseCtrl,
                                                    shadowPoints = ent.points.toList(),
                                                    showShadow = shadowToggleEnabled
                                                )
                                            } else {
                                                ent.copy(
                                                    controlPoints = baseCtrl,
                                                    showShadow = shadowToggleEnabled
                                                )
                                            }
                                        } else {
                                            ent
                                        }
                                    }
                                    undoStack = undoStack + current
                                    redoStack = emptyList()
                                    model = current.copy(entities = updatedEntities)
                                },
                                onEditControlMove = { ctrlIdx, newWorldPt ->
                                    val current = model ?: return@CadCanvasView
                                    val updatedEntities = current.entities.map { ent ->
                                        if (ent.id == selectedId && ent is DxfEntity.PolylineEntity) {
                                            val baseCtrl = if (ent.controlPoints.isNotEmpty()) {
                                                ent.controlPoints.toMutableList()
                                            } else {
                                                ent.points.toMutableList()
                                            }
                                            if (ctrlIdx in baseCtrl.indices) {
                                                baseCtrl[ctrlIdx] = newWorldPt
                                                rebuildEditedPolyline(ent, baseCtrl, ctrlIdx)
                                            } else {
                                                ent
                                            }
                                        } else {
                                            ent
                                        }
                                    }
                                    model = current.copy(entities = updatedEntities)
                                    statusText = "拖动控制点 #${ctrlIdx + 1}（局部更新）"
                                },
                                snappedPoint = snappedPoint,
                                fitCounter = fitCounter,
                                modifier = Modifier.fillMaxSize()
                            )

                            Column(
                                modifier = Modifier
                                    .align(Alignment.CenterStart)
                                    .padding(start = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                FloatingToolButton(
                                    label = "折线",
                                    active = activeTool == CanvasTool.DRAW_LINE,
                                    activeColor = Color(0xFFD97706),
                                    onClick = {
                                        if (activeTool == CanvasTool.DRAW_LINE) {
                                            if (drawPoints.size >= 2) {
                                                finishCurrentDrawing()
                                            }
                                            activeTool = CanvasTool.SELECT
                                            drawPoints = emptyList()
                                            snappedPoint = null
                                            statusText = "选择模式"
                                        } else {
                                            if (activeTool == CanvasTool.DRAW_ARC && drawPoints.size >= 3) {
                                                finishCurrentDrawing()
                                            }
                                            activeTool = CanvasTool.DRAW_LINE
                                            measureStart = null
                                            measureEnd = null
                                            measuredSegment = null
                                            drawPoints = emptyList()
                                            snappedPoint = null
                                            statusText = "折线(${activeColorPreset.label})：连续点选"
                                        }
                                    }
                                )
                                FloatingToolButton(
                                    label = "弧线",
                                    active = activeTool == CanvasTool.DRAW_ARC,
                                    activeColor = Color(0xFFDB2777),
                                    onClick = {
                                        if (activeTool == CanvasTool.DRAW_ARC) {
                                            if (drawPoints.size >= 3) {
                                                finishCurrentDrawing()
                                            }
                                            activeTool = CanvasTool.SELECT
                                            drawPoints = emptyList()
                                            snappedPoint = null
                                            statusText = "选择模式"
                                        } else {
                                            if (activeTool == CanvasTool.DRAW_LINE && drawPoints.size >= 2) {
                                                finishCurrentDrawing()
                                            }
                                            activeTool = CanvasTool.DRAW_ARC
                                            measureStart = null
                                            measureEnd = null
                                            measuredSegment = null
                                            drawPoints = emptyList()
                                            snappedPoint = null
                                            statusText = "弧线(${activeColorPreset.label})：点3点或更多"
                                        }
                                    }
                                )
                                FloatingToolButton(
                                    label = "编辑",
                                    active = activeTool == CanvasTool.EDIT_SHAPE,
                                    activeColor = Color(0xFF0284C7),
                                    onClick = {
                                        if (drawPoints.isNotEmpty()) finishCurrentDrawing()
                                        if (activeTool == CanvasTool.EDIT_SHAPE) {
                                            activeTool = CanvasTool.SELECT
                                            statusText = "选择模式"
                                        } else {
                                            activeTool = CanvasTool.EDIT_SHAPE
                                            measureStart = null
                                            measureEnd = null
                                            measuredSegment = null
                                            snappedPoint = null
                                            val curPoly = model?.entities?.firstOrNull {
                                                it.id == selectedId && it is DxfEntity.PolylineEntity
                                            }
                                            if (curPoly == null) {
                                                val lastDrawn = model?.entities?.lastOrNull {
                                                    it is DxfEntity.PolylineEntity &&
                                                        (it.layer == "CUSTOM_LINE" || it.layer == "CUSTOM_ARC")
                                                }
                                                if (lastDrawn != null) {
                                                    selectedId = lastDrawn.id
                                                }
                                            }
                                            statusText = "编辑模式：点选线/弧线并拖曳控制点"
                                        }
                                    }
                                )
                                Button(
                                    onClick = {
                                        activeColorPreset = activeColorPreset.next()
                                        statusText = "画线颜色: ${activeColorPreset.label}"
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color(0xCC1E293B),
                                        contentColor = Color.White
                                    ),
                                    modifier = Modifier
                                        .width(52.dp)
                                        .height(36.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(9.dp)
                                                .background(activeColorPreset.color, CircleShape)
                                        )
                                        Text(activeColorPreset.label, fontSize = 11.sp, maxLines = 1, softWrap = false)
                                    }
                                }
                                FloatingToolButton(
                                    label = if (shadowToggleEnabled) "影子开" else "影无关",
                                    active = shadowToggleEnabled,
                                    activeColor = Color(0xFFC084FC),
                                    onClick = {
                                        val updatedVal = !shadowToggleEnabled
                                        shadowToggleEnabled = updatedVal
                                        val current = model
                                        if (current != null) {
                                            val updatedEntities = current.entities.map { ent ->
                                                if (ent.id == selectedId && ent is DxfEntity.PolylineEntity) {
                                                    ent.copy(showShadow = updatedVal)
                                                } else {
                                                    ent
                                                }
                                            }
                                            model = current.copy(entities = updatedEntities)
                                        }
                                        statusText = if (updatedVal) "影子功能已开启，将显示/输出原位置轨迹" else "影子功能已隐藏"
                                    }
                                )
                            }

                            if (drawPoints.isNotEmpty()) {
                                val canFinish = (activeTool == CanvasTool.DRAW_LINE && drawPoints.size >= 2) ||
                                    (activeTool == CanvasTool.DRAW_ARC && drawPoints.size >= 3)
                                Column(
                                    modifier = Modifier
                                        .align(Alignment.CenterEnd)
                                        .padding(end = 6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    FloatingToolButton(
                                        label = "完成",
                                        active = canFinish,
                                        activeColor = Color(0xFF0284C7),
                                        enabled = canFinish,
                                        onClick = { finishCurrentDrawing() }
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(start = 6.dp, bottom = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                FloatingToolButton(
                                    label = if (showTexts) "文字开" else "文字",
                                    active = showTexts,
                                    activeColor = Color(0xFF2563EB),
                                    onClick = { showTexts = !showTexts }
                                )
                                FloatingToolButton(
                                    label = "测量",
                                    active = activeTool == CanvasTool.MEASURE,
                                    activeColor = Color(0xFF059669),
                                    onClick = {
                                        if (activeTool == CanvasTool.MEASURE) {
                                            activeTool = CanvasTool.SELECT
                                            measureStart = null
                                            measureEnd = null
                                            measuredSegment = null
                                            snappedPoint = null
                                            statusText = "选择模式"
                                        } else {
                                            if (drawPoints.isNotEmpty()) finishCurrentDrawing()
                                            activeTool = CanvasTool.MEASURE
                                            drawPoints = emptyList()
                                            measureStart = null
                                            measureEnd = null
                                            measuredSegment = null
                                            snappedPoint = null
                                            statusText = "测量模式：点线测长或依次点两点测距"
                                        }
                                    }
                                )
                            }

                            Row(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(end = 6.dp, bottom = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                FloatingToolButton(
                                    label = "撤销",
                                    active = false,
                                    activeColor = Color(0xFF334155),
                                    enabled = drawPoints.isNotEmpty() || undoStack.isNotEmpty(),
                                    onClick = {
                                        if (drawPoints.isNotEmpty()) {
                                            drawPoints = emptyList()
                                            snappedPoint = null
                                            statusText = "已取消当前绘制"
                                        } else if (undoStack.isNotEmpty()) {
                                            val prev = undoStack.last()
                                            undoStack = undoStack.dropLast(1)
                                            redoStack = redoStack + model!!
                                            model = prev
                                            selectedId = -1
                                            statusText = "已撤销"
                                        }
                                    }
                                )
                                FloatingToolButton(
                                    label = "重做",
                                    active = false,
                                    activeColor = Color(0xFF334155),
                                    enabled = redoStack.isNotEmpty(),
                                    onClick = {
                                        if (redoStack.isNotEmpty()) {
                                            val next = redoStack.last()
                                            redoStack = redoStack.dropLast(1)
                                            undoStack = undoStack + model!!
                                            model = next
                                            selectedId = -1
                                            statusText = "已重做"
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}