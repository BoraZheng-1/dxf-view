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
                            bestRef = Me
