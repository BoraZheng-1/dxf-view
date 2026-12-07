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
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.Charset
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

data class Pt2D(val x: Float, val y: Float)

enum class LengthUnit(val label: String, val mmFactor: Float) {
    MM("mm", 1f),
    CM("cm", 10f),
    INCH("inch", 25.4f);

    fun next(): LengthUnit = when (this) {
        MM -> CM
        CM -> INCH
        INCH -> MM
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

sealed class DxfEntity {
    abstract val id: Int
    abstract val layer: String
    abstract val isInternal: Boolean
    abstract val colorArgb: Int?
    abstract val dxfColorIndex: Int?

    data class LineEntity(
        override val id: Int,
        override val layer: String,
        val start: Pt2D,
        val end: Pt2D,
        override val isInternal: Boolean = false,
        override val colorArgb: Int? = null,
        override val dxfColorIndex: Int? = null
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
        val showShadow: Boolean = false
    ) : DxfEntity()

    data class CircleEntity(
        override val id: Int,
        override val layer: String,
        val center: Pt2D,
        val radius: Float,
        override val isInternal: Boolean = true,
        override val colorArgb: Int? = null,
        override val dxfColorIndex: Int? = null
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
        override val dxfColorIndex: Int? = null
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
        override val dxfColorIndex: Int? = null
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
    val length: Float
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

private fun buildMultiPointArcPolyline(
    id: Int,
    layer: String,
    pts: List<Pt2D>,
    colorArgb: Int?,
    dxfColorIndex: Int?
): DxfEntity.PolylineEntity? {
    if (pts.size < 3) return null
    val sampled = ArrayList<Pt2D>()

    sampled.addAll(sampleThreePointArc(pts[0], pts[1], pts[2], includeFirst = true, steps = 18))

    for (k in 3 until pts.size) {
        val prevEnd = sampled.last()
        val prevBefore = if (sampled.size >= 2) sampled[sampled.size - 2] else pts[k - 1]
        val target = pts[k]

        val tx = (prevEnd.x - prevBefore.x).toDouble()
        val ty = (prevEnd.y - prevBefore.y).toDouble()
        val tLen = hypot(tx, ty)

        if (tLen < 1e-6) {
            val mid = Pt2D((prevEnd.x + target.x) * 0.5f, (prevEnd.y + target.y) * 0.5f)
            sampled.addAll(sampleThreePointArc(prevEnd, mid, target, includeFirst = false, steps = 16))
        } else {
            val ux = tx / tLen
            val uy = ty / tLen
            val dx = (target.x - prevEnd.x).toDouble()
            val dy = (target.y - prevEnd.y).toDouble()
            val chordLen = hypot(dx, dy)
            if (chordLen < 1e-6) continue

            val dot = ux * dx + uy * dy
            val cross = ux * dy - uy * dx

            if (abs(cross) < 1e-5 || dot <= 0.0) {
                val mid = Pt2D(
                    x = (prevEnd.x + target.x) * 0.5f + (-uy * chordLen * 0.18).toFloat(),
                    y = (prevEnd.y + target.y) * 0.5f + (ux * chordLen * 0.18).toFloat()
                )
                sampled.addAll(sampleThreePointArc(prevEnd, mid, target, includeFirst = false, steps = 16))
            } else {
                val nx = -uy
                val ny = ux
                val denom = 2.0 * (nx * dx + ny * dy)
                if (abs(denom) < 1e-7) {
                    val steps = 16
                    for (s in 1..steps) {
                        val t = s.toDouble() / steps.toDouble()
                        sampled.add(
                            Pt2D(
                                x = (prevEnd.x + dx * t).toFloat(),
                                y = (prevEnd.y + dy * t).toFloat()
                            )
                        )
                    }
                } else {
                    val distToCenter = (dx * dx + dy * dy) / denom
                    val cx = prevEnd.x.toDouble() + nx * distToCenter
                    val cy = prevEnd.y.toDouble() + ny * distToCenter
                    val radius = hypot(prevEnd.x.toDouble() - cx, prevEnd.y.toDouble() - cy)

                    val aStart = Math.toDegrees(atan2(prevEnd.y.toDouble() - cy, prevEnd.x.toDouble() - cx))
                    val aEnd = Math.toDegrees(atan2(target.y.toDouble() - cy, target.x.toDouble() - cx))

                    val isLeftTurn = cross > 0.0
                    val sweep = if (isLeftTurn) {
                        var s = (aEnd - aStart) % 360.0
                        if (s <= 0.0) s += 360.0
                        s
                    } else {
                        var s = (aStart - aEnd) % 360.0
                        if (s <= 0.0) s += 360.0
                        -s
                    }

                    val steps = 16
                    for (s in 1..steps) {
                        val frac = s.toDouble() / steps.toDouble()
                        val curDeg = aStart + sweep * frac
                        val rad = Math.toRadians(curDeg)
                        sampled.add(
                            Pt2D(
                                x = (cx + radius * cos(rad)).toFloat(),
                                y = (cy + radius * sin(rad)).toFloat()
                            )
                        )
                    }
                    sampled[sampled.lastIndex] = target
                }
            }
        }
    }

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
        isSmoothArc = true
    )
}

private fun rebuildEditedPolyline(entity: DxfEntity.PolylineEntity, newControlPts: List<Pt2D>): DxfEntity.PolylineEntity {
    if (newControlPts.size < 2) return entity
    return if (entity.isSmoothArc && newControlPts.size >= 3) {
        val rebuilt = buildMultiPointArcPolyline(
            id = entity.id,
            layer = entity.layer,
            pts = newControlPts,
            colorArgb = entity.colorArgb,
            dxfColorIndex = entity.dxfColorIndex
        )
        rebuilt?.copy(
            closed = entity.closed,
            isInternal = entity.isInternal,
            shadowPoints = entity.shadowPoints,
            shadowControlPoints = entity.shadowControlPoints,
            showShadow = entity.showShadow
        ) ?: entity.copy(
            points = newControlPts,
            controlPoints = newControlPts
        )
    } else {
        entity.copy(
            points = newControlPts,
            controlPoints = newControlPts,
            isSmoothArc = false
        )
    }
}

private object DxfParser {
    private fun readAllBytes(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16384)
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun decodeText(bytes: ByteArray): String {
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

    fun parse(input: InputStream): DxfModel {
        val bytes = readAllBytes(input)
        val headerPrefix = String(bytes.copyOfRange(0, min(bytes.size, 32)), Charsets.US_ASCII)
        if (headerPrefix.startsWith("AutoCAD Binary DXF")) {
            return DxfModel(emptyList(), 0f, 0f, 100f, 100f, isBinaryDxf = true)
        }

        val text = decodeText(bytes)
        val lines = text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()

        val blocks = mutableMapOf<String, MutableList<DxfEntity>>()
        val entities = mutableListOf<DxfEntity>()
        var nextId = 1

        var section = ""
        var sawSectionZero = false
        var inBlocks = false
        var inEntities = false
        var currentBlockName: String? = null
        var inBlockEntities = false

        var currentType: String? = null
        val pairs = mutableListOf<Pair<Int, String>>()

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

            val layer = strVal(8, "0")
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
                            dxfColorIndex = rawColor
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
                                dxfColorIndex = rawColor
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
                            dxfColorIndex = rawColor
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
                                dxfColorIndex = rawColor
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
                                dxfColorIndex = rawColor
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
                                dxfColorIndex = rawColor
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
                                dxfColorIndex = rawColor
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
                                dxfColorIndex = rawColor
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
                                dxfColorIndex = rawColor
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
                                        dxfColorIndex = effIdx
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
                                        dxfColorIndex = effIdx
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
                                        dxfColorIndex = effIdx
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
                                        dxfColorIndex = effIdx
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
                                        dxfColorIndex = effIdx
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
        return DxfModel(entities, b[0], b[1], b[2], b[3], isBinaryDxf = false)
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

        val mmPerUnit = unit.mmFactor
        val marginMm = 15f
        val widthMm = max((maxX - minX) * mmPerUnit + marginMm * 2f, 50f)
        val heightMm = max((maxY - minY) * mmPerUnit + marginMm * 2f, 50f)
        val mmToPt = 72.0 / 25.4

        val pageWidthPt = max((widthMm * mmToPt).toInt(), 72)
        val pageHeightPt = max((heightMm * mmToPt).toInt(), 72)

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

        val originXMm = marginMm - minX * mmPerUnit
        val originYMm = marginMm + maxY * mmPerUnit

        fun toPt(pt: Pt2D): Pair<Float, Float> {
            val xPt = ((originXMm + pt.x * mmPerUnit) * mmToPt).toFloat()
            val yPt = ((originYMm - pt.y * mmPerUnit) * mmToPt).toFloat()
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
                    val rPt = (ent.radius * mmPerUnit * mmToPt).toFloat()
                    canvas.drawCircle(cx, cy, rPt, p)
                }
                is DxfEntity.ArcEntity -> {
                    val (cx, cy) = toPt(ent.center)
                    val rPt = (ent.radius * mmPerUnit * mmToPt).toFloat()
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
                        length = hypot(ent.end.x - ent.start.x, ent.end.y - ent.start.y)
                    )
                }
            }
            is DxfEntity.PolylineEntity -> {
                if (ent.points.size >= 2) {
                    for (i in 0 until ent.points.size - 1) {
                        val a = ent.points[i]
                        val b = ent.points[i + 1]
                        val d = distToSegment(worldPt, a, b)
                        if (d < bestDist) {
                            bestDist = d
                            bestRef = MeasuredSegmentRef(
                                entityId = ent.id,
                                segIndex = i,
                                a = a,
                                b = b,
                                length = hypot(b.x - a.x, b.y - a.y)
                            )
                        }
                    }
                    if (ent.closed) {
                        val a = ent.points.last()
                        val b = ent.points.first()
                        val d = distToSegment(worldPt, a, b)
                        if (d < bestDist) {
                            bestDist = d
                            bestRef = MeasuredSegmentRef(
                                entityId = ent.id,
                                segIndex = ent.points.size - 1,
                                a = a,
                                b = b,
                                length = hypot(b.x - a.x, b.y - a.y)
                            )
                        }
                    }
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
        String.format(
            Locale.US,
            "POLYLINE | 图层: %s | 顶点数: %d | %s",
            entity.layer,
            entity.points.size,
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
            textSize = 28f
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

    fun screenToWorld(pos: Offset): Pt2D = Pt2D(
        x = (pos.x - pan.x) / scale,
        y = -(pos.y - pan.y) / scale
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF0B1120))
            .pointerInput(model, scale, pan, activeTool, selectedId) {
                if (activeTool != CanvasTool.EDIT_SHAPE) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val currentModel = model
                    val selectedPoly = currentModel?.entities?.firstOrNull {
                        it.id == selectedId && it is DxfEntity.PolylineEntity
                    } as? DxfEntity.PolylineEntity

                    var draggingHandle = false
                    if (selectedPoly != null) {
                        val handles = if (selectedPoly.controlPoints.isNotEmpty()) {
                            selectedPoly.controlPoints
                        } else {
                            selectedPoly.points
                        }
                        val downWorld = screenToWorld(down.position)
                        val handleRadiusWorld = 34f / max(scale, 1e-4f)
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
                            onEditDragStart()
                            down.consume()
                        }
                    }

                    if (!draggingHandle) {
                        var pastTouchSlop = false
                        val touchSlop = viewConfiguration.touchSlop
                        do {
                            val event = awaitPointerEvent()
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
                                event.changes.forEach { it.consume() }
                            }
                        } while (event.changes.any { it.pressed })
                        return@awaitEachGesture
                    }

                    do {
                        val event = awaitPointerEvent()
                        val ch = event.changes.firstOrNull()
                        if (ch != null && ch.pressed) {
                            val idx = activeControlIdx
                            if (idx != null) {
                                onEditControlMove(idx, screenToWorld(ch.position))
                            }
                            ch.consume()
                        }
                    } while (event.changes.any { it.pressed })
                    activeControlIdx = null
                }
            }
            .pointerInput(activeTool) {
                if (activeTool == CanvasTool.EDIT_SHAPE) return@pointerInput
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var pastTouchSlop = false
                    val touchSlop = viewConfiguration.touchSlop

                    do {
                        val event = awaitPointerEvent()
                        if (event.changes.any { it.isConsumed }) break

                        val zoomChange = event.calculateZoom()
                        val panChange = event.calculatePan()
                        val centroid = event.calculateCentroid(useCurrent = true)

                        if (!pastTouchSlop) {
                            val zoomDist = abs(1f - zoomChange) * 100f
                            val panDist = event.calculateCentroidSize(useCurrent = false)
                            if (zoomDist > 1f || panDist > touchSlop || panChange.getDistance() > touchSlop) {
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
                }
            }
            .pointerInput(model, scale, pan, activeTool, showTexts, drawPoints, measureStart, measureEnd, measuredSegment) {
                detectTapGestures { tapPos ->
                    val currentModel = model ?: return@detectTapGestures
                    val worldTap = screenToWorld(tapPos)
                    val snapRadiusWorld = 36f / max(scale, 1e-4f)
                    val hitToleranceWorld = 28f / max(scale, 1e-4f)

                    if (activeTool == CanvasTool.MEASURE) {
                        val segHit = findNearestSegment(worldTap, currentModel.entities, hitToleranceWorld)
                        if (segHit != null && measureStart == null) {
                            onMeasureSegmentClick(segHit)
                            return@detectTapGestures
                        }
                        val (snapped, hitSnap) = snapToNearestPoint(worldTap, currentModel.entities, snapRadiusWorld)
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
                val customColor = ent.colorArgb?.let { Color(it) }

                val strokeColor = when {
                    customColor != null -> customColor
                    isSelected -> Color(0xFFFACC15)
                    else -> Color(0xFF38BDF8)
                }
                val strokeWidth = if (isSelected) 5f else if (customColor != null) 3.2f else 2.2f
                val effect: PathEffect? = if (!isSelected && ent.isInternal && customColor == null) dashedEffect else null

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
                                radius = if (isAct) 13f else 10f,
                                center = sp
                            )
                            drawCircle(
                                color = Color(0xFF0F172A),
                                radius = if (isAct) 6f else 4.5f,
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
                drawLine(
                    color = Color(0xFF34D399),
                    start = sa,
                    end = sb,
                    strokeWidth = 5f,
                    cap = StrokeCap.Round
                )
                drawCircle(color = Color(0xFF34D399), radius = 8f, center = sa)
                drawCircle(color = Color(0xFF34D399), radius = 8f, center = sb)
                val midX = (sa.x + sb.x) * 0.5f + 12f
                val midY = (sa.y + sb.y) * 0.5f - 12f
                nativeCanvas.drawText(
                    String.format(Locale.US, "%.2f %s", measuredSegment.length, unitLabel),
                    midX,
                    midY,
                    measureLabelPaint
                )
            }

            if (measureStart != null) {
                val p1 = worldToScreen(measureStart)
                drawCircle(color = Color(0xFF34D399), radius = 9f, center = p1)
                if (measureEnd != null) {
                    val p2 = worldToScreen(measureEnd)
                    drawLine(
                        color = Color(0xFF34D399),
                        start = p1,
                        end = p2,
                        strokeWidth = 3.5f,
                        cap = StrokeCap.Round
                    )
                    drawCircle(color = Color(0xFF34D399), radius = 9f, center = p2)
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
                    var undoStack by remember { mutableStateOf<List<DxfModel>>(emptyList()) }
                    var redoStack by remember { mutableStateOf<List<DxfModel>>(emptyList()) }
                    var nextEntityId by remember { mutableIntStateOf(100000) }
                    var currentBaseFileName by remember { mutableStateOf("pattern") }

                    var selectedId by remember { mutableIntStateOf(-1) }
                    var fitCounter by remember { mutableIntStateOf(0) }
                    var statusText by remember { mutableStateOf("请选择 DXF 文件") }
                    var currentUnit by remember { mutableStateOf(LengthUnit.MM) }
                    var pendingOpenUnit by remember { mutableStateOf(LengthUnit.MM) }
                    var showUnitPickerDialog by remember { mutableStateOf(false) }
                    var pendingUri by remember { mutableStateOf<Uri?>(null) }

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
                                isSmoothArc = false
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
                                dxfColorIndex = activeColorPreset.dxfColorIndex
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

                    fun loadDxfUri(uri: Uri, sourceUnit: LengthUnit) {
                        try {
                            currentBaseFileName = resolveDisplayName(this@MainActivity, uri)
                            contentResolver.openInputStream(uri)?.use { stream ->
                                val rawParsed = DxfParser.parse(stream)
                                val ratio = sourceUnit.mmFactor / currentUnit.mmFactor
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
                                    else -> "按 ${sourceUnit.label} 读入 -> ${currentUnit.label} | 图元: ${parsed.entities.size} (文字: $textCount)"
                                }
                            } ?: run {
                                statusText = "无法读取该文件"
                            }
                        } catch (e: Exception) {
                            statusText = "打开失败: ${e.message ?: "读取异常"}"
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
                                statusText = "已保存 DXF"
                            } catch (e: Exception) {
                                statusText = "保存失败: ${e.message ?: ""}"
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
                                statusText = "已导出 1:1 PDF (${currentBaseFileName}_1to1.pdf)"
                            } catch (e: Exception) {
                                statusText = "导出 PDF 失败: ${e.message ?: ""}"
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
                            loadDxfUri(uri, pendingOpenUnit)
                        }
                    }

                    LaunchedEffect(incomingUri) {
                        if (incomingUri != null) {
                            pendingUri = incomingUri
                            pendingOpenUnit = currentUnit
                            showUnitPickerDialog = true
                        }
                    }

                    if (showUnitPickerDialog) {
                        AlertDialog(
                            onDismissRequest = {
                                showUnitPickerDialog = false
                                pendingUri = null
                            },
                            title = { Text("选择 DXF 原始单位", fontSize = 16.sp) },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        "请选择该 DXF 文件导出时使用的单位（如 inch）：",
                                        fontSize = 13.sp
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        LengthUnit.entries.forEach { u ->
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
                                        val uriToOpen = pendingUri
                                        showUnitPickerDialog = false
                                        pendingUri = null
                                        if (uriToOpen != null) {
                                            loadDxfUri(uriToOpen, chosen)
                                        } else {
                                            picker.launch(arrayOf("*/*"))
                                        }
                                    }
                                ) {
                                    Text(if (pendingUri != null) "确定打开" else "选择文件")
                                }
                            },
                            dismissButton = {
                                TextButton(
                                    onClick = {
                                        showUnitPickerDialog = false
                                        pendingUri = null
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
                                onClick = {
                                    pendingUri = null
                                    pendingOpenUnit = currentUnit
                                    showUnitPickerDialog = true
                                }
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
                                        val ratio = prevUnit.mmFactor / nextUnit.mmFactor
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
                            Button(
                                onClick = {
                                    if (model != null) {
                                        saveDxfLauncher.launch("${currentBaseFileName}_edited.dxf")
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7))
                            ) {
                                Text("保存", fontSize = 12.sp, maxLines = 1, softWrap = false)
                            }
                            Button(
                                onClick = {
                                    if (model != null) {
                                        savePdfLauncher.launch("${currentBaseFileName}_1to1.pdf")
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF7C3AED))
                            ) {
                                Text("1:1 PDF", fontSize = 12.sp, maxLines = 1, softWrap = false)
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
                                        statusText = "已取消该线段长度"
                                    } else {
                                        measuredSegment = segHit
                                        measureStart = null
                                        measureEnd = null
                                        statusText = String.format(
                                            Locale.US,
                                            "线段长度: %.2f %s（再点同一线取消）",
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
                                        statusText = if (hitSnap) "测距起点已吸附" else "测距起点已定"
                                    } else {
                                        measureEnd = pt
                                        val dist = hypot(pt.x - measureStart!!.x, pt.y - measureStart!!.y)
                                        statusText = String.format(
                                            Locale.US,
                                            "距离: %.2f %s%s",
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
                                            if (ent.shadowPoints.isEmpty()) {
                                                ent.copy(
                                                    shadowControlPoints = ent.controlPoints.toList(),
                                                    shadowPoints = ent.points.toList(),
                                                    showShadow = shadowToggleEnabled
                                                )
                                            } else {
                                                ent.copy(showShadow = shadowToggleEnabled)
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
                                                rebuildEditedPolyline(ent, baseCtrl)
                                            } else {
                                                ent
                                            }
                                        } else {
                                            ent
                                        }
                                    }
                                    model = current.copy(entities = updatedEntities)
                                    statusText = "正在调整控制点 #${ctrlIdx + 1}"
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
                                            statusText = "测量模式：点线测长或点两点测距"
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