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
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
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
    ORANGE("橙", Color(0xFFF97316), 30),
    YELLOW("黄", Color(0xFFFACC15), 2),
    GREEN("绿", Color(0xFF22C55E), 3),
    CYAN("青", Color(0xFF06B6D4), 4),
    BLUE("蓝", Color(0xFF3B82F6), 5),
    PURPLE("紫", Color(0xFFA855F7), 6),
    WHITE("白", Color(0xFFFFFFFF), 7),
    BLACK("黑", Color(0xFF111827), 250);

    fun next(): DrawColorPreset {
        val list = entries
        return list[(ordinal + 1) % list.size]
    }
}

enum class LineThicknessPreset(val label: String, val pxWidth: Float) {
    THIN("细线", 2.2f),
    MEDIUM("中线", 4.0f),
    THICK("粗线", 6.2f),
    EXTRA_THICK("加粗", 8.5f);

    fun next(): LineThicknessPreset {
        val list = entries
        return list[(ordinal + 1) % list.size]
    }
}

enum class PolylineLineStyle(val label: String, val code: String) {
    DASHED("虚线", "DASH"),
    SOLID("实线", "SOLID"),
    WAVE("波浪线", "WAVE"),
    ARROW("箭头线", "ARROW")
}

enum class PieceToolSubMode(val label: String) {
    SELECT_PIECE("选择裁片"),
    ROTATE_PIECE("旋转样片"),
    FLIP_PIECE("翻转"),
    ALIGN_PIECE("定位"),
    PIECE_RECTANGLE("矩形"),
    PIECE_CIRCLE("圆"),
    PIECE_POLYGON("多边形"),
    SEAM_ALLOWANCE("缝份")
}

enum class LineToolSubMode(val label: String) {
    SELECT_LINE("选择线"),
    MOVE_LINE("移线"),
    POLYLINE("折线"),
    CIRCLE("圆"),
    RECTANGLE("矩形"),
    POLYGON("多边形"),
    DIVIDE("等分")
}

enum class MeasureSubMode {
    TWO_POINTS,
    LINE,
    AREA
}

enum class DivideSubMode {
    TWO_POINTS,
    ON_LINE
}

enum class PointToolSubMode {
    NONE,
    MOVE_POINTS,
    ADD_BY_TAP,
    REMOVE_BY_TAP
}

enum class MoveDirection4(val label: String, val ux: Float, val uy: Float) {
    UP("上", 0f, 1f),
    DOWN("下", 0f, -1f),
    LEFT("左", -1f, 0f),
    RIGHT("右", 1f, 0f)
}

data class ZipSourceEntry(
    val name: String,
    val rawBytes: ByteArray,
    val parsedAsText: Boolean,
    val lineSeparator: String = "\n"
)

data class ZipArchiveSession(
    val entries: List<ZipSourceEntry>,
    val parsedEntryCount: Int,
    val isProprietaryGerber: Boolean = false,
    val extractedSizes: List<String> = emptyList(),
    val diagnosticNote: String = ""
)

sealed class DxfEntity {
    abstract val id: Int
    abstract val layer: String
    abstract val isInternal: Boolean
    abstract val colorArgb: Int?
    abstract val dxfColorIndex: Int?
    abstract val sourceZipEntry: String?
    open val lineStyle: PolylineLineStyle = PolylineLineStyle.SOLID
    open val strokeWidthPx: Float? = null
    open val ownerPieceId: Int? = null

    data class LineEntity(
        override val id: Int,
        override val layer: String,
        val start: Pt2D,
        val end: Pt2D,
        override val isInternal: Boolean = false,
        override val colorArgb: Int? = null,
        override val dxfColorIndex: Int? = null,
        override val sourceZipEntry: String? = null,
        override val lineStyle: PolylineLineStyle = PolylineLineStyle.SOLID,
        override val strokeWidthPx: Float? = null,
        override val ownerPieceId: Int? = null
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
        val arcControlFlags: List<Boolean> = emptyList(),
        val isSmoothArc: Boolean = false,
        val shadowControlPoints: List<Pt2D> = emptyList(),
        val shadowPoints: List<Pt2D> = emptyList(),
        val showShadow: Boolean = false,
        val centerPoint: Pt2D? = null,
        override val sourceZipEntry: String? = null,
        override val lineStyle: PolylineLineStyle = PolylineLineStyle.SOLID,
        override val strokeWidthPx: Float? = null,
        override val ownerPieceId: Int? = null
    ) : DxfEntity()

    data class CircleEntity(
        override val id: Int,
        override val layer: String,
        val center: Pt2D,
        val radius: Float,
        override val isInternal: Boolean = true,
        override val colorArgb: Int? = null,
        override val dxfColorIndex: Int? = null,
        override val sourceZipEntry: String? = null,
        override val lineStyle: PolylineLineStyle = PolylineLineStyle.DASHED,
        override val strokeWidthPx: Float? = null,
        override val ownerPieceId: Int? = null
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
        override val sourceZipEntry: String? = null,
        override val lineStyle: PolylineLineStyle = PolylineLineStyle.SOLID,
        override val strokeWidthPx: Float? = null,
        override val ownerPieceId: Int? = null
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
        override val sourceZipEntry: String? = null,
        override val ownerPieceId: Int? = null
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
    PIECE_TOOL,
    LINE_TOOL,
    MEASURE,
    POINT_TOOL
}

data class MeasuredSegmentRef(
    val entityId: Int,
    val segIndex: Int,
    val pathPoints: List<Pt2D>,
    val length: Float,
    val labelPrefix: String = "",
    val isWholeCurve: Boolean = false
)

data class MeasuredAreaRef(
    val id: Int,
    val polygonPoints: List<Pt2D>,
    val area: Float,
    val label: String
)

data class DividedLineMarker(
    val id: Int,
    val divisions: Int,
    val targetEntityId: Int? = null,
    val p1: Pt2D? = null,
    val p2: Pt2D? = null
)

private val PIECE_FILL_PALETTE_40 = listOf(
    Color(0x66EF4444),
    Color(0x663B82F6),
    Color(0x6622C55E),
    Color(0x66F59E0B),
    Color(0x66A855F7),
    Color(0x6606B6D4),
    Color(0x66EC4899),
    Color(0x6684CC16),
    Color(0x66F97316),
    Color(0x666366F1)
)

private fun parseLineStyleFromLayer(layer: String, isInternal: Boolean): PolylineLineStyle {
    val upper = layer.uppercase(Locale.ROOT)
    return when {
        upper.contains("ARROW") || upper.contains("DOTDASH") || layer.contains("箭头") || layer.contains("点划线") -> PolylineLineStyle.ARROW
        upper.contains("WAVE") || layer.contains("波浪") -> PolylineLineStyle.WAVE
        upper.contains("SOLID") || layer.contains("实线") -> PolylineLineStyle.SOLID
        upper.contains("DASH") || layer.contains("虚线") || isInternal -> PolylineLineStyle.DASHED
        else -> PolylineLineStyle.SOLID
    }
}

private fun buildStyleLayerName(basePrefix: String, style: PolylineLineStyle): String =
    "${basePrefix}_${style.code}"

private fun updateLayerWithStyle(oldLayer: String, style: PolylineLineStyle): String {
    val stripped = oldLayer
        .removeSuffix("_DASH")
        .removeSuffix("_SOLID")
        .removeSuffix("_WAVE")
        .removeSuffix("_DOTDASH")
        .removeSuffix("_ARROW")
        .ifBlank { "CUSTOM_LINE" }
    return "${stripped}_${style.code}"
}

private fun withOwnerPieceId(ent: DxfEntity, pieceId: Int?): DxfEntity = when (ent) {
    is DxfEntity.LineEntity -> ent.copy(ownerPieceId = pieceId)
    is DxfEntity.PolylineEntity -> ent.copy(ownerPieceId = pieceId)
    is DxfEntity.CircleEntity -> ent.copy(ownerPieceId = pieceId)
    is DxfEntity.ArcEntity -> ent.copy(ownerPieceId = pieceId)
    is DxfEntity.TextEntity -> ent.copy(ownerPieceId = pieceId)
}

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
                ent.centerPoint?.let(::includePt)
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
                shadowControlPoints = ent.shadowControlPoints.map { Pt2D(it.x * ratio, it.y * ratio) },
                centerPoint = ent.centerPoint?.let { Pt2D(it.x * ratio, it.y * ratio) }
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

private fun entityBounds(ent: DxfEntity): FloatArray =
    computeBounds(listOf(ent), includeTexts = false)

private fun isPointInsidePolygon(pt: Pt2D, poly: List<Pt2D>): Boolean {
    if (poly.size < 3) return false
    var inside = false
    var j = poly.size - 1
    for (i in poly.indices) {
        val xi = poly[i].x
        val yi = poly[i].y
        val xj = poly[j].x
        val yj = poly[j].y
        val intersect = ((yi > pt.y) != (yj > pt.y)) &&
            (pt.x < (xj - xi) * (pt.y - yi) / ((yj - yi).let { if (abs(it) < 1e-6f) 1e-6f else it }) + xi)
        if (intersect) inside = !inside
        j = i
    }
    return inside
}

private fun entitySamplePoints(ent: DxfEntity): List<Pt2D> = when (ent) {
    is DxfEntity.LineEntity -> listOf(
        ent.start,
        Pt2D((ent.start.x + ent.end.x) * 0.5f, (ent.start.y + ent.end.y) * 0.5f),
        ent.end
    )
    is DxfEntity.PolylineEntity -> if (ent.points.isNotEmpty()) ent.points else ent.controlPoints
    is DxfEntity.CircleEntity -> listOf(
        ent.center,
        Pt2D(ent.center.x + ent.radius, ent.center.y),
        Pt2D(ent.center.x - ent.radius, ent.center.y),
        Pt2D(ent.center.x, ent.center.y + ent.radius),
        Pt2D(ent.center.x, ent.center.y - ent.radius)
    )
    is DxfEntity.ArcEntity -> {
        val midDeg = (ent.startAngleDeg + ent.endAngleDeg) * 0.5f
        val sRad = Math.toRadians(ent.startAngleDeg.toDouble())
        val mRad = Math.toRadians(midDeg.toDouble())
        val eRad = Math.toRadians(ent.endAngleDeg.toDouble())
        listOf(
            Pt2D((ent.center.x + ent.radius * cos(sRad)).toFloat(), (ent.center.y + ent.radius * sin(sRad)).toFloat()),
            Pt2D((ent.center.x + ent.radius * cos(mRad)).toFloat(), (ent.center.y + ent.radius * sin(mRad)).toFloat()),
            Pt2D((ent.center.x + ent.radius * cos(eRad)).toFloat(), (ent.center.y + ent.radius * sin(eRad)).toFloat())
        )
    }
    is DxfEntity.TextEntity -> listOf(ent.position)
}

private fun isOuterSolidEntity(ent: DxfEntity): Boolean {
    if (ent.layer.contains("SEAM", ignoreCase = true) || ent.layer.contains("缝份")) return false
    if (ent.isInternal) return false
    if (ent.lineStyle == PolylineLineStyle.DASHED) return false
    return when (ent) {
        is DxfEntity.PolylineEntity -> ent.points.size >= 3
        is DxfEntity.LineEntity -> true
        is DxfEntity.ArcEntity -> true
        else -> false
    }
}

private fun isPointNearPolygonBoundary(pt: Pt2D, poly: List<Pt2D>, tol: Float): Boolean {
    if (poly.size < 2) return false
    for (i in 0 until poly.size - 1) {
        if (distToSegment(pt, poly[i], poly[i + 1]) <= tol) return true
    }
    if (poly.size >= 3 && distToSegment(pt, poly.last(), poly.first()) <= tol) return true
    return false
}

private fun polygonAreaAbs(poly: List<Pt2D>): Float {
    if (poly.size < 3) return 0f
    var sum = 0.0
    for (i in poly.indices) {
        val a = poly[i]
        val b = poly[(i + 1) % poly.size]
        sum += (a.x.toDouble() * b.y.toDouble()) - (b.x.toDouble() * a.y.toDouble())
    }
    return (abs(sum) * 0.5).toFloat()
}

private fun polygonCentroid(poly: List<Pt2D>): Pt2D {
    if (poly.isEmpty()) return Pt2D(0f, 0f)
    if (poly.size < 3) {
        return Pt2D(poly.map { it.x }.average().toFloat(), poly.map { it.y }.average().toFloat())
    }
    var area6 = 0.0
    var cx6 = 0.0
    var cy6 = 0.0
    for (i in poly.indices) {
        val a = poly[i]
        val b = poly[(i + 1) % poly.size]
        val cross = (a.x.toDouble() * b.y.toDouble()) - (b.x.toDouble() * a.y.toDouble())
        area6 += cross
        cx6 += (a.x.toDouble() + b.x.toDouble()) * cross
        cy6 += (a.y.toDouble() + b.y.toDouble()) * cross
    }
    if (abs(area6) < 1e-6) {
        return Pt2D(poly.map { it.x }.average().toFloat(), poly.map { it.y }.average().toFloat())
    }
    return Pt2D((cx6 / (3.0 * area6)).toFloat(), (cy6 / (3.0 * area6)).toFloat())
}

private fun offsetClosedPolygonOutward(poly: List<Pt2D>, offsetDist: Float): List<Pt2D> {
    if (poly.size < 3 || abs(offsetDist) <= 1e-5f) return poly
    val clean = ArrayList<Pt2D>(poly.size)
    for (p in poly) {
        if (clean.isEmpty() || hypot(p.x - clean.last().x, p.y - clean.last().y) > 1e-4f) {
            clean.add(p)
        }
    }
    if (clean.size >= 2 && hypot(clean.first().x - clean.last().x, clean.first().y - clean.last().y) <= 1e-4f) {
        clean.removeAt(clean.lastIndex)
    }
    val n = clean.size
    if (n < 3) return poly

    var signedArea2 = 0.0
    for (i in 0 until n) {
        val a = clean[i]
        val b = clean[(i + 1) % n]
        signedArea2 += a.x.toDouble() * b.y.toDouble() - b.x.toDouble() * a.y.toDouble()
    }
    val isCcw = signedArea2 > 0.0

    fun outwardNormal(a: Pt2D, b: Pt2D): Pt2D {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val len = hypot(dx, dy)
        if (len <= 1e-6f) return Pt2D(0f, 0f)
        return if (isCcw) {
            Pt2D(dy / len, -dx / len)
        } else {
            Pt2D(-dy / len, dx / len)
        }
    }

    val result = ArrayList<Pt2D>(n)
    for (i in 0 until n) {
        val prev = clean[(i - 1 + n) % n]
        val curr = clean[i]
        val next = clean[(i + 1) % n]

        val n1 = outwardNormal(prev, curr)
        val n2 = outwardNormal(curr, next)

        val p1A = Pt2D(prev.x + n1.x * offsetDist, prev.y + n1.y * offsetDist)
        val d1x = curr.x - prev.x
        val d1y = curr.y - prev.y

        val p2A = Pt2D(curr.x + n2.x * offsetDist, curr.y + n2.y * offsetDist)
        val d2x = next.x - curr.x
        val d2y = next.y - curr.y

        val denom = d1x * d2y - d1y * d2x
        if (abs(denom) <= 1e-5f) {
            result.add(Pt2D(curr.x + n2.x * offsetDist, curr.y + n2.y * offsetDist))
        } else {
            val t = ((p2A.x - p1A.x) * d2y - (p2A.y - p1A.y) * d2x) / denom
            val ix = p1A.x + t * d1x
            val iy = p1A.y + t * d1y
            val miterDist = hypot(ix - curr.x, iy - curr.y)
            val maxMiter = abs(offsetDist) * 3.0f
            if (miterDist > maxMiter && miterDist > 1e-5f) {
                val scale = maxMiter / miterDist
                result.add(Pt2D(curr.x + (ix - curr.x) * scale, curr.y + (iy - curr.y) * scale))
            } else {
                result.add(Pt2D(ix, iy))
            }
        }
    }
    return result
}

private fun findContainingPieceAtPoint(
    pt: Pt2D,
    entities: List<DxfEntity>,
    tol: Float = 2.0f
): DxfEntity.PolylineEntity? {
    val outerPolys = entities.filterIsInstance<DxfEntity.PolylineEntity>()
        .filter { it.points.size >= 3 && isOuterSolidEntity(it) }
    var bestPoly: DxfEntity.PolylineEntity? = null
    var bestArea = Float.POSITIVE_INFINITY
    for (outer in outerPolys) {
        if (isPointInsidePolygon(pt, outer.points) || isPointNearPolygonBoundary(pt, outer.points, tol)) {
            val area = polygonAreaAbs(outer.points)
            if (area < bestArea) {
                bestArea = area
                bestPoly = outer
            }
        }
    }
    return bestPoly
}

private fun isPointInsideAnyPieceOrSeam(
    pt: Pt2D,
    entities: List<DxfEntity>,
    tol: Float = 2.5f
): Boolean {
    for (ent in entities) {
        when (ent) {
            is DxfEntity.PolylineEntity -> {
                if (ent.points.size >= 3 && (ent.closed || isOuterSolidEntity(ent))) {
                    if (isPointInsidePolygon(pt, ent.points) || isPointNearPolygonBoundary(pt, ent.points, tol)) {
                        return true
                    }
                }
            }
            is DxfEntity.CircleEntity -> {
                if (hypot(pt.x - ent.center.x, pt.y - ent.center.y) <= ent.radius + tol) {
                    return true
                }
            }
            else -> Unit
        }
    }
    return false
}

private fun doesPolygonOverlapExistingPieces(
    newPoly: List<Pt2D>,
    entities: List<DxfEntity>
): Boolean {
    if (newPoly.size < 3) return false
    for (p in newPoly) {
        if (isPointInsideAnyPieceOrSeam(p, entities, 1.0f)) return true
    }
    val c = polygonCentroid(newPoly)
    if (isPointInsideAnyPieceOrSeam(c, entities, 1.0f)) return true
    val existingOuter = entities.filterIsInstance<DxfEntity.PolylineEntity>()
        .filter { it.points.size >= 3 && isOuterSolidEntity(it) }
    for (ex in existingOuter) {
        for (ep in ex.points) {
            if (isPointInsidePolygon(ep, newPoly)) return true
        }
    }
    return false
}

private fun findContainingPieceIdForPoints(
    pts: List<Pt2D>,
    entities: List<DxfEntity>
): Int? {
    if (pts.isEmpty()) return null
    val outerPolys = entities.filter { it is DxfEntity.PolylineEntity && it.points.size >= 3 && isOuterSolidEntity(it) }
        .map { it as DxfEntity.PolylineEntity }
    if (outerPolys.isEmpty()) return null

    var bestPieceId: Int? = null
    var bestArea = Float.POSITIVE_INFINITY

    for (outer in outerPolys) {
        val insideCount = pts.count { p ->
            isPointInsidePolygon(p, outer.points) || isPointNearPolygonBoundary(p, outer.points, 2.0f)
        }
        if (insideCount * 2 >= pts.size) {
            val area = polygonAreaAbs(outer.points)
            if (area < bestArea) {
                bestArea = area
                bestPieceId = outer.id
            }
        }
    }
    return bestPieceId
}

private fun collectPieceGroupIds(entities: List<DxfEntity>, anchorEnt: DxfEntity): Set<Int> {
    val rootPieceId = anchorEnt.ownerPieceId ?: if (isOuterSolidEntity(anchorEnt)) anchorEnt.id else null
    if (rootPieceId != null) {
        val owned = entities.filter { it.id == rootPieceId || it.ownerPieceId == rootPieceId }.map { it.id }
        if (owned.isNotEmpty()) return owned.toCollection(LinkedHashSet())
    }

    if (anchorEnt.layer.startsWith("CUSTOM_LINE") || anchorEnt.layer.startsWith("CUSTOM_ARC") || anchorEnt.layer.startsWith("CUSTOM_SHAPE")) {
        return setOf(anchorEnt.id)
    }

    val sameZip = entities.filter {
        (it.sourceZipEntry?.trim().orEmpty()) == (anchorEnt.sourceZipEntry?.trim().orEmpty())
    }
    val pool = if (sameZip.isNotEmpty()) sameZip else entities

    val anchorBounds = entityBounds(anchorEnt)
    val aMinX = anchorBounds[0]
    val aMinY = anchorBounds[1]
    val aMaxX = anchorBounds[2]
    val aMaxY = anchorBounds[3]
    val aW = max(aMaxX - aMinX, 1f)
    val aH = max(aMaxY - aMinY, 1f)
    val margin = max(min(aW, aH) * 0.04f, 1.5f)

    val anchorPoly: List<Pt2D>? = when (anchorEnt) {
        is DxfEntity.PolylineEntity -> if (anchorEnt.points.size >= 3) anchorEnt.points else null
        else -> null
    }
    val anchorArea = anchorPoly?.let(::polygonAreaAbs) ?: (aW * aH)

    val otherOuterPieces: List<Pair<Int, List<Pt2D>>> = pool.mapNotNull { other ->
        if (other.id == anchorEnt.id) return@mapNotNull null
        if (!isOuterSolidEntity(other) || other !is DxfEntity.PolylineEntity || other.points.size < 3) return@mapNotNull null
        other.id to other.points
    }

    val group = LinkedHashSet<Int>()
    group.add(anchorEnt.id)

    for (cand in pool) {
        if (cand.id == anchorEnt.id) continue
        if (cand is DxfEntity.TextEntity) continue
        if (cand.ownerPieceId != null && cand.ownerPieceId != anchorEnt.id) continue
        if (isOuterSolidEntity(cand)) continue

        val cBounds = entityBounds(cand)
        val cMinX = cBounds[0]
        val cMinY = cBounds[1]
        val cMaxX = cBounds[2]
        val cMaxY = cBounds[3]
        val cW = max(cMaxX - cMinX, 0f)
        val cH = max(cMaxY - cMinY, 0f)

        if (cW > aW * 1.02f || cH > aH * 1.02f) continue

        val withinBox =
            cMinX >= (aMinX - margin) &&
                cMaxX <= (aMaxX + margin) &&
                cMinY >= (aMinY - margin) &&
                cMaxY <= (aMaxY + margin)
        if (!withinBox) continue

        val samples = entitySamplePoints(cand)
        if (samples.isEmpty()) continue

        val insideOrNearEdge = if (anchorPoly != null) {
            val matchCount = samples.count { p ->
                isPointInsidePolygon(p, anchorPoly) || isPointNearPolygonBoundary(p, anchorPoly, margin * 1.5f)
            }
            matchCount * 2 >= samples.size
        } else {
            true
        }
        if (!insideOrNearEdge) continue

        val belongsToOtherPiece = otherOuterPieces.any { (_, oPoly) ->
            val oArea = polygonAreaAbs(oPoly)
            if (oArea > anchorArea * 1.05f) return@any false
            val insideOrOnOther = samples.count { p ->
                isPointInsidePolygon(p, oPoly) || isPointNearPolygonBoundary(p, oPoly, margin * 1.5f)
            }
            insideOrOnOther * 2 >= samples.size
        }
        if (belongsToOtherPiece) continue

        group.add(cand.id)
    }

    return group
}

private fun assignPieceOwnershipOnLoad(entities: List<DxfEntity>): List<DxfEntity> {
    val outerPieces = entities.filter { it is DxfEntity.PolylineEntity && it.points.size >= 3 && isOuterSolidEntity(it) }
        .map { it as DxfEntity.PolylineEntity }
    if (outerPieces.isEmpty()) return entities

    val pieceMeta = outerPieces.map { poly ->
        val b = entityBounds(poly)
        Triple(poly, b, polygonAreaAbs(poly.points))
    }

    return entities.map { ent ->
        if (ent is DxfEntity.PolylineEntity && ent.points.size >= 3 && isOuterSolidEntity(ent)) {
            withOwnerPieceId(ent, ent.id)
        } else if (ent is DxfEntity.TextEntity) {
            ent
        } else {
            val samples = entitySamplePoints(ent)
            if (samples.isEmpty()) return@map ent
            val b = entityBounds(ent)
            val eW = max(b[2] - b[0], 0f)
            val eH = max(b[3] - b[1], 0f)

            var chosenId: Int? = null
            var smallestArea = Float.POSITIVE_INFINITY

            for ((poly, pBounds, pArea) in pieceMeta) {
                val pW = max(pBounds[2] - pBounds[0], 1f)
                val pH = max(pBounds[3] - pBounds[1], 1f)
                if (eW > pW * 1.02f || eH > pH * 1.02f) continue
                val margin = max(min(pW, pH) * 0.04f, 1.5f)
                val insideCount = samples.count { p ->
                    isPointInsidePolygon(p, poly.points) || isPointNearPolygonBoundary(p, poly.points, margin * 1.5f)
                }
                if (insideCount * 2 >= samples.size && pArea < smallestArea) {
                    smallestArea = pArea
                    chosenId = poly.id
                }
            }
            if (chosenId != null) withOwnerPieceId(ent, chosenId) else ent
        }
    }
}

private fun computeGroupAnchor(entities: List<DxfEntity>, groupIds: Set<Int>): Pt2D {
    val targetList = entities.filter { it.id in groupIds }
    val b = computeBounds(targetList, includeTexts = false)
    return Pt2D((b[0] + b[2]) * 0.5f, (b[1] + b[3]) * 0.5f)
}

private fun rotatePointAround(pt: Pt2D, pivot: Pt2D, angleDeg: Float): Pt2D {
    val rad = Math.toRadians(angleDeg.toDouble())
    val c = cos(rad)
    val s = sin(rad)
    val dx = (pt.x - pivot.x).toDouble()
    val dy = (pt.y - pivot.y).toDouble()
    return Pt2D(
        x = (pivot.x + dx * c - dy * s).toFloat(),
        y = (pivot.y + dx * s + dy * c).toFloat()
    )
}

private fun transformEntity(
    ent: DxfEntity,
    dx: Float,
    dy: Float,
    pivot: Pt2D,
    angleDeg: Float
): DxfEntity {
    fun xform(pt: Pt2D): Pt2D {
        val rot = if (abs(angleDeg) > 1e-6f) rotatePointAround(pt, pivot, angleDeg) else pt
        return Pt2D(rot.x + dx, rot.y + dy)
    }

    return when (ent) {
        is DxfEntity.LineEntity -> ent.copy(
            start = xform(ent.start),
            end = xform(ent.end)
        )
        is DxfEntity.PolylineEntity -> ent.copy(
            points = ent.points.map(::xform),
            controlPoints = ent.controlPoints.map(::xform),
            centerPoint = ent.centerPoint?.let(::xform)
        )
        is DxfEntity.CircleEntity -> ent.copy(
            center = xform(ent.center)
        )
        is DxfEntity.ArcEntity -> ent.copy(
            center = xform(ent.center),
            startAngleDeg = ent.startAngleDeg + angleDeg,
            endAngleDeg = ent.endAngleDeg + angleDeg
        )
        is DxfEntity.TextEntity -> ent.copy(
            position = xform(ent.position),
            rotationDeg = ent.rotationDeg + angleDeg
        )
    }
}

private fun flipEntity(
    ent: DxfEntity,
    pivot: Pt2D,
    flipHorizontalX: Boolean
): DxfEntity {
    fun xform(pt: Pt2D): Pt2D = if (flipHorizontalX) {
        Pt2D(2f * pivot.x - pt.x, pt.y)
    } else {
        Pt2D(pt.x, 2f * pivot.y - pt.y)
    }

    return when (ent) {
        is DxfEntity.LineEntity -> ent.copy(
            start = xform(ent.start),
            end = xform(ent.end)
        )
        is DxfEntity.PolylineEntity -> ent.copy(
            points = ent.points.map(::xform),
            controlPoints = ent.controlPoints.map(::xform),
            centerPoint = ent.centerPoint?.let(::xform)
        )
        is DxfEntity.CircleEntity -> ent.copy(
            center = xform(ent.center)
        )
        is DxfEntity.ArcEntity -> {
            val newStart: Float
            val newEnd: Float
            if (flipHorizontalX) {
                newStart = 180f - ent.endAngleDeg
                newEnd = 180f - ent.startAngleDeg
            } else {
                newStart = -ent.endAngleDeg
                newEnd = -ent.startAngleDeg
            }
            ent.copy(
                center = xform(ent.center),
                startAngleDeg = newStart,
                endAngleDeg = newEnd
            )
        }
        is DxfEntity.TextEntity -> ent.copy(
            position = xform(ent.position),
            rotationDeg = if (flipHorizontalX) 180f - ent.rotationDeg else -ent.rotationDeg
        )
    }
}

private fun resamplePolylineUniformly(
    pts: List<Pt2D>,
    closed: Boolean,
    targetCount: Int
): List<Pt2D> {
    if (pts.size < 2 || targetCount < 2) return pts
    val workPts = if (closed && pts.size >= 3) pts + pts.first() else pts
    val cumDist = FloatArray(workPts.size)
    var totalLen = 0f
    for (i in 1 until workPts.size) {
        totalLen += hypot(workPts[i].x - workPts[i - 1].x, workPts[i].y - workPts[i - 1].y)
        cumDist[i] = totalLen
    }
    if (totalLen <= 1e-6f) {
        return List(targetCount) { workPts.first() }
    }

    val denom = if (closed) targetCount.toFloat() else (targetCount - 1).toFloat()
    val result = ArrayList<Pt2D>(targetCount)
    var segIdx = 0
    for (k in 0 until targetCount) {
        val targetD = if (!closed && k == targetCount - 1) totalLen else (totalLen * (k.toFloat() / denom))
        while (segIdx < cumDist.size - 2 && cumDist[segIdx + 1] < targetD) {
            segIdx++
        }
        val d0 = cumDist[segIdx]
        val d1 = cumDist[segIdx + 1]
        val segLen = d1 - d0
        val t = if (segLen <= 1e-6f) 0f else ((targetD - d0) / segLen).coerceIn(0f, 1f)
        val p0 = workPts[segIdx]
        val p1 = workPts[segIdx + 1]
        result.add(
            Pt2D(
                x = p0.x + (p1.x - p0.x) * t,
                y = p0.y + (p1.y - p0.y) * t
            )
        )
    }
    if (!closed && result.isNotEmpty()) {
        result[0] = pts.first()
        result[result.lastIndex] = pts.last()
    }
    return result
}

private fun getEntityPolylinePathAndLength(ent: DxfEntity): Pair<List<Pt2D>, Float>? = when (ent) {
    is DxfEntity.LineEntity -> {
        val pts = listOf(ent.start, ent.end)
        pts to hypot(ent.end.x - ent.start.x, ent.end.y - ent.start.y)
    }
    is DxfEntity.PolylineEntity -> {
        if (ent.points.size < 2) null
        else {
            val pts = buildWholePolylinePath(ent.points, ent.closed)
            pts to polylineLength(ent.points, ent.closed)
        }
    }
    is DxfEntity.ArcEntity -> {
        val sweepDeg = (ent.endAngleDeg - ent.startAngleDeg).let { diff ->
            val norm = diff % 360f
            if (norm <= 0f) norm + 360f else norm
        }
        val steps = 28
        val arcPts = (0..steps).map { i ->
            val deg = ent.startAngleDeg + sweepDeg * (i.toFloat() / steps.toFloat())
            val rad = Math.toRadians(deg.toDouble())
            Pt2D(
                (ent.center.x + ent.radius * cos(rad)).toFloat(),
                (ent.center.y + ent.radius * sin(rad)).toFloat()
            )
        }
        arcPts to (ent.radius * Math.toRadians(sweepDeg.toDouble())).toFloat()
    }
    is DxfEntity.CircleEntity -> {
        val steps = 36
        val circlePts = (0..steps).map { i ->
            val rad = (2.0 * PI) * (i.toDouble() / steps.toDouble())
            Pt2D(
                (ent.center.x + ent.radius * cos(rad)).toFloat(),
                (ent.center.y + ent.radius * sin(rad)).toFloat()
            )
        }
        circlePts to (2.0 * PI * ent.radius).toFloat()
    }
    else -> null
}

private fun computeDividedPointsOnPath(pathPts: List<Pt2D>, closed: Boolean, divisions: Int): List<Pt2D> {
    if (pathPts.size < 2 || divisions < 2) return emptyList()
    val work = if (closed && pathPts.size >= 3) pathPts + pathPts.first() else pathPts
    val cum = FloatArray(work.size)
    var total = 0f
    for (i in 1 until work.size) {
        total += hypot(work[i].x - work[i - 1].x, work[i].y - work[i - 1].y)
        cum[i] = total
    }
    if (total <= 1e-6f) return emptyList()

    val out = ArrayList<Pt2D>()
    var segIdx = 0
    for (k in 1 until divisions) {
        val targetD = total * (k.toFloat() / divisions.toFloat())
        while (segIdx < cum.size - 2 && cum[segIdx + 1] < targetD) {
            segIdx++
        }
        val d0 = cum[segIdx]
        val d1 = cum[segIdx + 1]
        val segLen = d1 - d0
        val t = if (segLen <= 1e-6f) 0f else ((targetD - d0) / segLen).coerceIn(0f, 1f)
        out.add(
            Pt2D(
                x = work[segIdx].x + (work[segIdx + 1].x - work[segIdx].x) * t,
                y = work[segIdx].y + (work[segIdx + 1].y - work[segIdx].y) * t
            )
        )
    }
    return out
}

private fun computeDividedSegmentMidpoints(pathPts: List<Pt2D>, divisions: Int): List<Pt2D> {
    if (pathPts.size < 2 || divisions < 2) return emptyList()
    val cum = FloatArray(pathPts.size)
    var total = 0f
    for (i in 1 until pathPts.size) {
        total += hypot(pathPts[i].x - pathPts[i - 1].x, pathPts[i].y - pathPts[i - 1].y)
        cum[i] = total
    }
    if (total <= 1e-6f) return emptyList()

    val out = ArrayList<Pt2D>(divisions)
    var segIdx = 0
    for (k in 0 until divisions) {
        val targetD = total * ((k + 0.5f) / divisions.toFloat())
        while (segIdx < cum.size - 2 && cum[segIdx + 1] < targetD) {
            segIdx++
        }
        val d0 = cum[segIdx]
        val d1 = cum[segIdx + 1]
        val segLen = d1 - d0
        val t = if (segLen <= 1e-6f) 0f else ((targetD - d0) / segLen).coerceIn(0f, 1f)
        out.add(
            Pt2D(
                x = pathPts[segIdx].x + (pathPts[segIdx + 1].x - pathPts[segIdx].x) * t,
                y = pathPts[segIdx].y + (pathPts[segIdx + 1].y - pathPts[segIdx].y) * t
            )
        )
    }
    return out
}

private fun sampleSmoothSplineSegment(
    p0: Pt2D,
    p1: Pt2D,
    p2: Pt2D,
    p3: Pt2D,
    includeFirst: Boolean,
    steps: Int = 18
): List<Pt2D> {
    val out = ArrayList<Pt2D>(steps + 1)
    val startStep = if (includeFirst) 0 else 1
    for (s in startStep..steps) {
        val t = s.toFloat() / steps.toFloat()
        val t2 = t * t
        val t3 = t2 * t
        val x = 0.5f * (
            (2f * p1.x) +
                (-p0.x + p2.x) * t +
                (2f * p0.x - 5f * p1.x + 4f * p2.x - p3.x) * t2 +
                (-p0.x + 3f * p1.x - 3f * p2.x + p3.x) * t3
            )
        val y = 0.5f * (
            (2f * p1.y) +
                (-p0.y + p2.y) * t +
                (2f * p0.y - 5f * p1.y + 4f * p2.y - p3.y) * t2 +
                (-p0.y + 3f * p1.y - 3f * p2.y + p3.y) * t3
            )
        out.add(Pt2D(x, y))
    }
    if (out.isNotEmpty()) {
        out[out.lastIndex] = p2
    }
    return out
}

private fun buildHybridControlPolyline(
    id: Int,
    layer: String,
    ctrlPts: List<Pt2D>,
    arcFlags: List<Boolean>,
    colorArgb: Int?,
    dxfColorIndex: Int?,
    closed: Boolean = false,
    isInternal: Boolean = false,
    sourceZipEntry: String? = null,
    lineStyle: PolylineLineStyle = PolylineLineStyle.SOLID,
    strokeWidthPx: Float? = null,
    ownerPieceId: Int? = null,
    centerPoint: Pt2D? = null
): DxfEntity.PolylineEntity? {
    if (ctrlPts.size < 2) return null
    val flags = List(ctrlPts.size) { idx -> arcFlags.getOrElse(idx) { false } }
    val hasAnyArc = flags.any { it }

    if (!hasAnyArc) {
        return DxfEntity.PolylineEntity(
            id = id,
            layer = layer,
            points = ctrlPts.toList(),
            closed = closed,
            isInternal = isInternal,
            colorArgb = colorArgb,
            dxfColorIndex = dxfColorIndex,
            controlPoints = ctrlPts.toList(),
            arcControlFlags = flags,
            isSmoothArc = false,
            centerPoint = centerPoint,
            sourceZipEntry = sourceZipEntry,
            lineStyle = lineStyle,
            strokeWidthPx = strokeWidthPx,
            ownerPieceId = ownerPieceId
        )
    }

    val sampled = ArrayList<Pt2D>()
    val n = ctrlPts.size
    val segCount = if (closed && n >= 3) n else n - 1

    for (seg in 0 until segCount) {
        val idx1 = seg
        val idx2 = (seg + 1) % n
        val p1 = ctrlPts[idx1]
        val p2 = ctrlPts[idx2]
        val segIsSmooth = flags[idx1] || flags[idx2]
        if (!segIsSmooth) {
            if (sampled.isEmpty()) {
                sampled.add(p1)
            }
            sampled.add(p2)
        } else {
            val idx0 = if (closed) (idx1 - 1 + n) % n else max(0, idx1 - 1)
            val idx3 = if (closed) (idx2 + 1) % n else min(n - 1, idx2 + 1)
            val p0 = ctrlPts[idx0]
            val p3 = ctrlPts[idx3]
            sampled.addAll(
                sampleSmoothSplineSegment(
                    p0 = p0,
                    p1 = p1,
                    p2 = p2,
                    p3 = p3,
                    includeFirst = sampled.isEmpty(),
                    steps = 18
                )
            )
        }
    }

    if (sampled.size < 2) return null
    return DxfEntity.PolylineEntity(
        id = id,
        layer = layer,
        points = sampled,
        closed = closed,
        isInternal = isInternal,
        colorArgb = colorArgb,
        dxfColorIndex = dxfColorIndex,
        controlPoints = ctrlPts.toList(),
        arcControlFlags = flags,
        isSmoothArc = true,
        centerPoint = centerPoint,
        sourceZipEntry = sourceZipEntry,
        lineStyle = lineStyle,
        strokeWidthPx = strokeWidthPx,
        ownerPieceId = ownerPieceId
    )
}

private fun rebuildEditedPolyline(
    entity: DxfEntity.PolylineEntity,
    newControlPts: List<Pt2D>,
    newArcFlags: List<Boolean>
): DxfEntity.PolylineEntity {
    if (newControlPts.size < 2) return entity
    val rebuilt = buildHybridControlPolyline(
        id = entity.id,
        layer = entity.layer,
        ctrlPts = newControlPts,
        arcFlags = newArcFlags,
        colorArgb = entity.colorArgb,
        dxfColorIndex = entity.dxfColorIndex,
        closed = entity.closed,
        isInternal = entity.isInternal,
        sourceZipEntry = entity.sourceZipEntry,
        lineStyle = entity.lineStyle,
        strokeWidthPx = entity.strokeWidthPx,
        ownerPieceId = entity.ownerPieceId,
        centerPoint = entity.centerPoint
    ) ?: return entity.copy(
        points = newControlPts,
        controlPoints = newControlPts,
        arcControlFlags = newArcFlags,
        isSmoothArc = newArcFlags.any { it }
    )
    return rebuilt.copy(
        shadowPoints = entity.shadowPoints,
        shadowControlPoints = entity.shadowControlPoints,
        showShadow = entity.showShadow
    )
}

private fun simplifyControlPointsPreservingShape(
    entity: DxfEntity.PolylineEntity,
    targetCount: Int
): DxfEntity.PolylineEntity {
    val highResCurve = if (entity.points.size >= 2) {
        entity.points
    } else if (entity.controlPoints.size >= 2) {
        entity.controlPoints
    } else {
        return entity
    }

    val clampedTarget = targetCount.coerceIn(2, max(2, highResCurve.size))
    val sampledCtrl = resamplePolylineUniformly(highResCurve, entity.closed, clampedTarget)
    val cleanFlags = List(sampledCtrl.size) { false }

    return entity.copy(
        points = sampledCtrl,
        controlPoints = sampledCtrl,
        arcControlFlags = cleanFlags,
        isSmoothArc = false
    )
}

private fun addControlPointAtTap(
    entity: DxfEntity.PolylineEntity,
    tapWorld: Pt2D
): Pair<DxfEntity.PolylineEntity, Int> {
    val baseCtrl = (if (entity.controlPoints.isNotEmpty()) entity.controlPoints else entity.points).toMutableList()
    val baseFlags = MutableList(baseCtrl.size) { i -> entity.arcControlFlags.getOrElse(i) { false } }
    if (baseCtrl.size < 2) return entity to 0

    var bestInsertAfter = 0
    var bestDist = Float.POSITIVE_INFINITY
    for (i in 0 until baseCtrl.size - 1) {
        val d = distToSegment(tapWorld, baseCtrl[i], baseCtrl[i + 1])
        if (d < bestDist) {
            bestDist = d
            bestInsertAfter = i
        }
    }
    if (entity.closed && baseCtrl.size >= 3) {
        val dClose = distToSegment(tapWorld, baseCtrl.last(), baseCtrl.first())
        if (dClose < bestDist) {
            bestInsertAfter = baseCtrl.lastIndex
        }
    }

    val newIdx = (bestInsertAfter + 1).coerceIn(0, baseCtrl.size)
    baseCtrl.add(newIdx, tapWorld)
    baseFlags.add(newIdx, false)
    val rebuilt = rebuildEditedPolyline(entity, baseCtrl, baseFlags)
    return rebuilt to newIdx
}

private fun removeControlPointAtTap(
    entity: DxfEntity.PolylineEntity,
    tapWorld: Pt2D,
    hitRadiusWorld: Float
): Pair<DxfEntity.PolylineEntity, Int>? {
    val baseCtrl = (if (entity.controlPoints.isNotEmpty()) entity.controlPoints else entity.points).toMutableList()
    val baseFlags = MutableList(baseCtrl.size) { i -> entity.arcControlFlags.getOrElse(i) { false } }
    if (baseCtrl.size <= 2) return null

    var bestIdx = -1
    var bestDist = hitRadiusWorld
    baseCtrl.forEachIndexed { idx, cp ->
        val d = hypot(tapWorld.x - cp.x, tapWorld.y - cp.y)
        if (d < bestDist) {
            bestDist = d
            bestIdx = idx
        }
    }
    if (bestIdx < 0) return null

    baseCtrl.removeAt(bestIdx)
    baseFlags.removeAt(bestIdx)
    val nextIdx = bestIdx.coerceIn(0, baseCtrl.size - 1)
    val rebuilt = rebuildEditedPolyline(entity, baseCtrl, baseFlags)
    return rebuilt to nextIdx
}

private fun buildRectanglePoints(p1: Pt2D, p2: Pt2D): List<Pt2D> = listOf(
    Pt2D(p1.x, p1.y),
    Pt2D(p2.x, p1.y),
    Pt2D(p2.x, p2.y),
    Pt2D(p1.x, p2.y)
)

private fun buildRegularPolygonPoints(center: Pt2D, radius: Float, sides: Int, startAngleRad: Double = -PI / 2.0): List<Pt2D> {
    val n = sides.coerceIn(3, 64)
    val r = max(radius, 0.1f)
    return (0 until n).map { i ->
        val theta = startAngleRad + (2.0 * PI * i.toDouble() / n.toDouble())
        Pt2D(
            x = (center.x + r * cos(theta)).toFloat(),
            y = (center.y + r * sin(theta)).toFloat()
        )
    }
}

private fun applyDimensionOrXyToDrawingPoints(
    currentPts: List<Pt2D>,
    anchorPt: Pt2D?,
    lengthVal: Float?,
    dxVal: Float?,
    dyVal: Float?,
    entities: List<DxfEntity>
): List<Pt2D> {
    if (dxVal != null || dyVal != null) {
        val offX = dxVal ?: 0f
        val offY = dyVal ?: 0f
        if (currentPts.isEmpty()) {
            val base = anchorPt ?: return emptyList()
            return listOf(base, Pt2D(base.x + offX, base.y + offY))
        }
        val prev = currentPts.last()
        return currentPts + Pt2D(prev.x + offX, prev.y + offY)
    }

    val dimensionValue = lengthVal ?: return currentPts
    val absVal = abs(dimensionValue)
    if (absVal <= 1e-5f) return currentPts

    if (currentPts.isEmpty()) {
        val base = anchorPt ?: return emptyList()
        val walked = walkAlongPieceContourFromEndpoint(base, dimensionValue, entities)
        return listOf(walked ?: base)
    }

    if (currentPts.size == 1) {
        val p0 = currentPts[0]
        val walked = walkAlongPieceContourFromEndpoint(p0, dimensionValue, entities)
        if (walked != null && hypot(walked.x - p0.x, walked.y - p0.y) > 1e-3f) {
            return listOf(p0, walked)
        }
        val target = anchorPt ?: Pt2D(p0.x + absVal, p0.y)
        val dx = target.x - p0.x
        val dy = target.y - p0.y
        val len = hypot(dx, dy)
        val (ux, uy) = if (len > 1e-5f) (dx / len) to (dy / len) else (1f to 0f)
        return listOf(p0, Pt2D(p0.x + ux * dimensionValue, p0.y + uy * dimensionValue))
    }

    val prev = currentPts[currentPts.size - 2]
    val last = currentPts.last()
    val dx = last.x - prev.x
    val dy = last.y - prev.y
    val len = hypot(dx, dy)
    val (ux, uy) = if (len > 1e-5f) (dx / len) to (dy / len) else (1f to 0f)
    val updated = currentPts.toMutableList()
    updated[updated.lastIndex] = Pt2D(prev.x + ux * dimensionValue, prev.y + uy * dimensionValue)
    return updated
}

private fun walkAlongPieceContourFromEndpoint(
    seedPt: Pt2D,
    distFromEndpoint: Float,
    entities: List<DxfEntity>
): Pt2D? {
    if (abs(distFromEndpoint) <= 1e-5f) return seedPt

    val candidateContours = entities.filterIsInstance<DxfEntity.PolylineEntity>()
        .filter { it.points.size >= 2 && isOuterSolidEntity(it) }

    var bestContour: DxfEntity.PolylineEntity? = null
    var bestVertexIdx = -1
    var bestDist = Float.POSITIVE_INFINITY

    for (poly in candidateContours) {
        poly.points.forEachIndexed { idx, v ->
            val d = hypot(seedPt.x - v.x, seedPt.y - v.y)
            if (d < bestDist) {
                bestDist = d
                bestContour = poly
                bestVertexIdx = idx
            }
        }
    }

    val contour = bestContour ?: return null
    if (bestVertexIdx < 0 || bestDist > 12f) return null

    val pts = contour.points
    val n = pts.size
    if (n < 2) return null

    val forwardPts = ArrayList<Pt2D>()
    if (contour.closed && n >= 3) {
        for (i in 0 until n) {
            forwardPts.add(pts[(bestVertexIdx + i) % n])
        }
        forwardPts.add(pts[bestVertexIdx])
    } else {
        for (i in bestVertexIdx until n) {
            forwardPts.add(pts[i])
        }
    }

    val backwardPts = ArrayList<Pt2D>()
    if (contour.closed && n >= 3) {
        for (i in 0 until n) {
            backwardPts.add(pts[(bestVertexIdx - i + n * 4) % n])
        }
        backwardPts.add(pts[bestVertexIdx])
    } else {
        for (i in bestVertexIdx downTo 0) {
            backwardPts.add(pts[i])
        }
    }

    fun walkAlongChain(chain: List<Pt2D>, targetD: Float): Pt2D? {
        if (chain.size < 2) return null
        val absD = abs(targetD)
        var rem = absD
        for (i in 0 until chain.size - 1) {
            val a = chain[i]
            val b = chain[i + 1]
            val len = hypot(b.x - a.x, b.y - a.y)
            if (len <= 1e-6f) continue
            if (rem <= len) {
                val t = rem / len
                return Pt2D(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)
            }
            rem -= len
        }
        return chain.last()
    }

    return if (distFromEndpoint >= 0f) {
        walkAlongChain(forwardPts, distFromEndpoint) ?: walkAlongChain(backwardPts, distFromEndpoint)
    } else {
        walkAlongChain(backwardPts, distFromEndpoint) ?: walkAlongChain(forwardPts, distFromEndpoint)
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

    fun detectInsUnitsFromBytes(bytes: ByteArray): Pair<LengthUnit?, String> {
        if (bytes.isEmpty()) return null to "空文件"
        val headerPrefix = String(bytes.copyOfRange(0, min(bytes.size, 32)), Charsets.US_ASCII)
        if (headerPrefix.startsWith("AutoCAD Binary DXF")) {
            return null to "二进制 DXF"
        }
        val text = decodeText(bytes)
        val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        var inHeader = false
        var sawSectionZero = false
        var sawInsUnits = false
        var sawCode70 = false

        var i = 0
        while (i + 1 < lines.size) {
            val code = lines[i].toIntOrNull()
            val value = lines[i + 1]
            i += 2
            if (code == null) continue

            if (code == 0 && value == "SECTION") {
                sawSectionZero = true
                continue
            }
            if (code == 2 && sawSectionZero) {
                inHeader = (value == "HEADER")
                sawSectionZero = false
                continue
            }
            sawSectionZero = false

            if (code == 0 && value == "ENDSEC") {
                if (inHeader) break
                continue
            }
            if (inHeader && code == 0 && value == "ENTITIES") {
                break
            }

            if (inHeader) {
                if (code == 9 && value == "\$INSUNITS") {
                    sawInsUnits = true
                    sawCode70 = false
                    continue
                }
                if (sawInsUnits) {
                    if (code == 70) {
                        sawCode70 = true
                    } else if (sawCode70) {
                        val unitCode = value.toIntOrNull()
                        return when (unitCode) {
                            1 -> LengthUnit.INCH to "\$INSUNITS=1 (inch)"
                            4 -> LengthUnit.MM to "\$INSUNITS=4 (mm)"
                            5 -> LengthUnit.CM to "\$INSUNITS=5 (cm)"
                            0 -> null to "\$INSUNITS=0 (无单位)"
                            2 -> null to "\$INSUNITS=2 (ft)"
                            6 -> null to "\$INSUNITS=6 (m)"
                            9 -> null to "\$INSUNITS=9 (mil)"
                            else -> null to "\$INSUNITS=${unitCode ?: value}"
                        }
                    }
                }
            }
        }
        return null to "未找到 \$INSUNITS"
    }

    private fun looksLikePlainText(bytes: ByteArray): Boolean {
        if (bytes.isEmpty()) return false
        val sampleLen = min(bytes.size, 4096)
        var nonPrintable = 0
        for (i in 0 until sampleLen) {
            val b = bytes[i].toInt() and 0xFF
            if (b == 0x00 || (b < 0x09) || (b in 0x0E..0x1F) || b == 0x7F) {
                nonPrintable++
            }
        }
        return nonPrintable.toFloat() / sampleLen.toFloat() < 0.03f
    }

    private fun isXggtBinaryTmp(bytes: ByteArray): Boolean {
        if (bytes.size < 16) return false
        val head = String(bytes.copyOfRange(0, min(bytes.size, 64)), Charsets.US_ASCII)
        return head.contains("XGGT") || head.contains("IXPORT") || head.contains("DB5.")
    }

    private fun extractGarmentSizesFromBinary(bytes: ByteArray): List<String> {
        val decoded = try {
            String(bytes, Charset.forName("GB18030"))
        } catch (_: Exception) {
            String(bytes, Charsets.ISO_8859_1)
        }
        val knownSizes = listOf("XXS", "XS", "2XS", "3XS", "4XS", "S", "M", "L", "XL", "2XL", "3XL", "4XL", "5XL", "6XL", "7XL", "XXL", "XXXL")
        val found = LinkedHashSet<String>()
        val tokenRegex = Regex("""\b(?:[2-7]?X{1,3}S|[2-7]?X{1,4}L|XXL|XXXL|S|M|L)\b""", RegexOption.IGNORE_CASE)
        tokenRegex.findAll(decoded).forEach { m ->
            val upper = m.value.uppercase(Locale.ROOT)
            if (knownSizes.contains(upper)) {
                found.add(upper)
            }
        }
        return found.toList()
    }

    private fun inspectAndProbeXggtEntry(
        bytes: ByteArray,
        entryName: String,
        startId: Int
    ): Pair<List<DxfEntity>, Int> {
        val id = startId
        val pieceLabel = entryName.substringAfterLast('/').substringBeforeLast('.').ifBlank { "GERBER_TMP" }
        val asciiScan = try {
            String(bytes, Charset.forName("ISO-8859-1"))
        } catch (_: Exception) {
            ""
        }
        val hasPlainCoordMarker = asciiScan.contains("X") && asciiScan.contains("Y") &&
            Regex("""X[+-]?\d+(?:\.\d+)?\s*Y[+-]?\d+(?:\.\d+)?""").containsMatchIn(asciiScan)
        if (hasPlainCoordMarker) {
            return parseGerberAsciiEntry(bytes, entryName, id)
        }

        if (bytes.size >= 64) {
            val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val runs = mutableListOf<List<Pt2D>>()
            val cur = mutableListOf<Pt2D>()
            var pos = 0
            while (pos <= bytes.size - 8) {
                val x = buf.getFloat(pos)
                val y = buf.getFloat(pos + 4)
                val finiteRange = x.isFinite() && y.isFinite() &&
                    abs(x) in 1f..5000f && abs(y) in 1f..5000f
                if (finiteRange) {
                    val prev = cur.lastOrNull()
                    if (prev == null || hypot(x - prev.x, y - prev.y) in 0.2f..600f) {
                        cur.add(Pt2D(x, y))
                        pos += 8
                        continue
                    }
                }
                if (cur.size >= 8) {
                    val minX = cur.minOf { it.x }
                    val maxX = cur.maxOf { it.x }
                    val minY = cur.minOf { it.y }
                    val maxY = cur.maxOf { it.y }
                    if ((maxX - minX) > 15f && (maxY - minY) > 15f) {
                        runs.add(cur.toList())
                    }
                }
                cur.clear()
                pos += 4
            }
            if (cur.size >= 8) {
                val minX = cur.minOf { it.x }
                val maxX = cur.maxOf { it.x }
                val minY = cur.minOf { it.y }
                val maxY = cur.maxOf { it.y }
                if ((maxX - minX) > 15f && (maxY - minY) > 15f) {
                    runs.add(cur.toList())
                }
            }
            if (runs.isNotEmpty() && runs.size <= 30) {
                var nextLocalId = id
                val out = mutableListOf<DxfEntity>()
                runs.forEachIndexed { idx, pts ->
                    out.add(
                        DxfEntity.PolylineEntity(
                            id = nextLocalId++,
                            layer = "TMP:$pieceLabel#$idx",
                            points = pts,
                            closed = false,
                            isInternal = false,
                            colorArgb = null,
                            dxfColorIndex = null,
                            sourceZipEntry = entryName,
                            lineStyle = PolylineLineStyle.SOLID
                        )
                    )
                }
                return out to nextLocalId
            }
        }

        return emptyList<DxfEntity>() to id
    }

    private fun cleanAndFilterText(raw: String): String? {
        val step1 = raw
            .replace("\\P", "\n")
            .replace("\\p", "\n")
            .replace(Regex("""\\[FfHhCcQqWwAaTt][^;]*;"""), "")
            .replace("{", "")
            .replace("}", "")
            .replace("\ufffd", "")
            .replace("◆", "")
            .replace(Regex("""[\x00-\x09\x0B-\x1F\x7F]"""), "")

        val cleaned = step1
            .split("\n")
            .map { s -> s.replace(Regex("""\s+"""), " ").trim() }
            .filter { s -> s.isNotEmpty() }
            .filterNot { s ->
                s.matches(Regex("""^#\s*\d+$""")) || s.matches(Regex("""^[Pp]\d+$"""))
            }
            .joinToString("\n")
            .trim()

        return if (cleaned.isEmpty()) null else cleaned
    }

    private fun isInternalLayer(layer: String, isClosed: Boolean = false): Boolean {
        val l = layer.lowercase(Locale.ROOT)
        if (l.contains("内") || l.contains("省") || l.contains("折") || l.contains("辅助") ||
            l.contains("内部") || l.contains("internal") || l.contains("dart") || l.contains("fold") ||
            l.contains("seam") || l.contains("缝份")
        ) {
            return true
        }
        if (l.contains("外") || l.contains("轮廓") || l.contains("裁片") || l.contains("outline") || l.contains("cut")) {
            return false
        }
        return !isClosed
    }

    private fun aciToArgb(aci: Int?): Int? = when (aci) {
        1 -> DrawColorPreset.RED.color.toArgb()
        30 -> DrawColorPreset.ORANGE.color.toArgb()
        2 -> DrawColorPreset.YELLOW.color.toArgb()
        3 -> DrawColorPreset.GREEN.color.toArgb()
        4 -> DrawColorPreset.CYAN.color.toArgb()
        5 -> DrawColorPreset.BLUE.color.toArgb()
        6 -> DrawColorPreset.PURPLE.color.toArgb()
        7 -> DrawColorPreset.WHITE.color.toArgb()
        250 -> DrawColorPreset.BLACK.color.toArgb()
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
                    val isInt = isInternalLayer(layer, isClosed = false)
                    targetList.add(
                        DxfEntity.LineEntity(
                            id = nextId++,
                            layer = layer,
                            start = p1,
                            end = p2,
                            isInternal = isInt,
                            colorArgb = mappedColor,
                            dxfColorIndex = rawColor,
                            sourceZipEntry = sourceZipEntry,
                            lineStyle = parseLineStyleFromLayer(layer, isInt)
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
                        val isInt = isInternalLayer(layer, isClosed = closed)
                        targetList.add(
                            DxfEntity.PolylineEntity(
                                id = nextId++,
                                layer = layer,
                                points = pts,
                                closed = closed,
                                isInternal = isInt,
                                colorArgb = mappedColor,
                                dxfColorIndex = rawColor,
                                sourceZipEntry = sourceZipEntry,
                                lineStyle = parseLineStyleFromLayer(layer, isInt)
                            )
                        )
                    }
                }
                "POLYLINE" -> {
                    val closed = (intVal(70, 0) and 1) == 1
                    val isInt = isInternalLayer(layer, isClosed = closed)
                    targetList.add(
                        DxfEntity.PolylineEntity(
                            id = nextId++,
                            layer = layer,
                            points = mutableListOf(),
                            closed = closed,
                            isInternal = isInt,
                            colorArgb = mappedColor,
                            dxfColorIndex = rawColor,
                            sourceZipEntry = sourceZipEntry,
                            lineStyle = parseLineStyleFromLayer(layer, isInt)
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
                                sourceZipEntry = sourceZipEntry,
                                lineStyle = PolylineLineStyle.DASHED
                            )
                        )
                    }
                }
                "ARC" -> {
                    val r = floatVal(40)
                    if (r > 0f) {
                        val isInt = isInternalLayer(layer, isClosed = false)
                        targetList.add(
                            DxfEntity.ArcEntity(
                                id = nextId++,
                                layer = layer,
                                center = Pt2D(floatVal(10), floatVal(20)),
                                radius = r,
                                startAngleDeg = floatVal(50),
                                endAngleDeg = floatVal(51),
                                isInternal = isInt,
                                colorArgb = mappedColor,
                                dxfColorIndex = rawColor,
                                sourceZipEntry = sourceZipEntry,
                                lineStyle = parseLineStyleFromLayer(layer, isInt)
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
                        val isInt = isInternalLayer(layer, isClosed = isFull)
                        targetList.add(
                            DxfEntity.PolylineEntity(
                                id = nextId++,
                                layer = layer,
                                points = pts,
                                closed = isFull,
                                isInternal = isInt,
                                colorArgb = mappedColor,
                                dxfColorIndex = rawColor,
                                sourceZipEntry = sourceZipEntry,
                                lineStyle = parseLineStyleFromLayer(layer, isInt)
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
                        val isInt = isInternalLayer(layer, isClosed = closed)
                        targetList.add(
                            DxfEntity.PolylineEntity(
                                id = nextId++,
                                layer = layer,
                                points = ctrlPts,
                                closed = closed,
                                isInternal = isInt,
                                colorArgb = mappedColor,
                                dxfColorIndex = rawColor,
                                sourceZipEntry = sourceZipEntry,
                                lineStyle = parseLineStyleFromLayer(layer, isInt)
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
                                val isInt = isInternalLayer(mappedLayer, isClosed = false)
                                targetList.add(
                                    DxfEntity.LineEntity(
                                        id = nextId++,
                                        layer = mappedLayer,
                                        start = xform(bEnt.start),
                                        end = xform(bEnt.end),
                                        isInternal = isInt,
                                        colorArgb = effArgb,
                                        dxfColorIndex = effIdx,
                                        sourceZipEntry = sourceZipEntry,
                                        lineStyle = parseLineStyleFromLayer(mappedLayer, isInt)
                                    )
                                )
                            }
                            is DxfEntity.PolylineEntity -> {
                                val isInt = isInternalLayer(mappedLayer, isClosed = bEnt.closed)
                                targetList.add(
                                    DxfEntity.PolylineEntity(
                                        id = nextId++,
                                        layer = mappedLayer,
                                        points = bEnt.points.map(::xform),
                                        closed = bEnt.closed,
                                        isInternal = isInt,
                                        colorArgb = effArgb,
                                        dxfColorIndex = effIdx,
                                        sourceZipEntry = sourceZipEntry,
                                        lineStyle = parseLineStyleFromLayer(mappedLayer, isInt)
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
                                        sourceZipEntry = sourceZipEntry,
                                        lineStyle = PolylineLineStyle.DASHED
                                    )
                                )
                            }
                            is DxfEntity.ArcEntity -> {
                                val isInt = isInternalLayer(mappedLayer, isClosed = false)
                                targetList.add(
                                    DxfEntity.ArcEntity(
                                        id = nextId++,
                                        layer = mappedLayer,
                                        center = xform(bEnt.center),
                                        radius = bEnt.radius * abs(sx),
                                        startAngleDeg = bEnt.startAngleDeg + rotDeg,
                                        endAngleDeg = bEnt.endAngleDeg + rotDeg,
                                        isInternal = isInt,
                                        colorArgb = effArgb,
                                        dxfColorIndex = effIdx,
                                        sourceZipEntry = sourceZipEntry,
                                        lineStyle = parseLineStyleFromLayer(mappedLayer, isInt)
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

        val ownedEntities = assignPieceOwnershipOnLoad(entities)
        val b = computeBounds(ownedEntities)
        return DxfModel(ownedEntities, b[0], b[1], b[2], b[3], isBinaryDxf = false) to nextId
    }

    fun parse(input: InputStream): DxfModel = parseBytes(readAllBytes(input), startId = 1).first

    fun parseGerberAsciiEntry(
        bytes: ByteArray,
        entryName: String,
        startId: Int
    ): Pair<List<DxfEntity>, Int> {
        val text = decodeText(bytes)
        val out = mutableListOf<DxfEntity>()
        var id = startId
        var currentPts = mutableListOf<Pt2D>()
        var currentPiece = entryName.substringAfterLast('/').substringBeforeLast('.').ifBlank { "GERBER" }

        fun flushPts(closed: Boolean = false) {
            if (currentPts.size >= 2) {
                out.add(
                    DxfEntity.PolylineEntity(
                        id = id++,
                        layer = "GBR:$currentPiece",
                        points = currentPts.toList(),
                        closed = closed,
                        isInternal = false,
                        colorArgb = null,
                        dxfColorIndex = null,
                        sourceZipEntry = entryName,
                        lineStyle = PolylineLineStyle.SOLID
                    )
                )
            }
            currentPts = mutableListOf()
        }

        val xyRegex = Regex("""X\s*([+-]?\d+(?:\.\d+)?)\s*[,;:\s]*Y\s*([+-]?\d+(?:\.\d+)?)""", RegexOption.IGNORE_CASE)
        val numPairRegex = Regex("""^\s*([+-]?\d+(?:\.\d+)?)\s*[,;\s]\s*([+-]?\d+(?:\.\d+)?)\s*$""")

        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            val upper = line.uppercase(Locale.ROOT)
            if (upper.startsWith("PIECE") || upper.startsWith("PN ") || upper.startsWith("PART")) {
                flushPts(false)
                val partName = line.split(Regex("""[\s:=]+""")).getOrNull(1)?.trim()
                if (!partName.isNullOrBlank()) currentPiece = partName
                continue
            }
            if (upper == "END" || upper == "EOF" || upper.startsWith("END ")) {
                flushPts(false)
                continue
            }
            val xyMatch = xyRegex.find(line)
            if (xyMatch != null) {
                val x = xyMatch.groupValues[1].toFloatOrNull()
                val y = xyMatch.groupValues[2].toFloatOrNull()
                if (x != null && y != null && x.isFinite() && y.isFinite()) {
                    if (upper.startsWith("M") || upper.startsWith("MOVE") || upper.startsWith("PNT")) {
                        flushPts(false)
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
                flushPts(false)
            }
        }
        flushPts(false)

        return out to id
    }

    fun parseZipArchiveWithSession(input: InputStream, startId: Int = 1): Triple<DxfModel, Int, ZipArchiveSession> {
        val allEntities = mutableListOf<DxfEntity>()
        val sourceEntries = mutableListOf<ZipSourceEntry>()
        var nextId = startId
        var parsedEntryCount = 0
        var proprietaryTmpCount = 0
        val extractedSizes = LinkedHashSet<String>()

        ZipInputStream(input).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                if (entry.isDirectory) {
                    zis.closeEntry()
                    continue
                }
                val entryBytes = readAllBytes(zis)
                zis.closeEntry()

                val nameLower = entry.name.lowercase(Locale.ROOT)
                val shortLayer = entry.name.substringAfterLast('/').substringBeforeLast('.').ifBlank { "ZIP" }
                val isText = entryBytes.isNotEmpty() && looksLikePlainText(entryBytes)
                val sep = if (isText) {
                    val sample = decodeText(entryBytes)
                    if (sample.contains("\r\n")) "\r\n" else "\n"
                } else {
                    "\n"
                }

                sourceEntries.add(
                    ZipSourceEntry(
                        name = entry.name,
                        rawBytes = entryBytes,
                        parsedAsText = isText,
                        lineSeparator = sep
                    )
                )

                if (entryBytes.isEmpty()) continue

                if (isXggtBinaryTmp(entryBytes)) {
                    proprietaryTmpCount++
                    extractedSizes.addAll(extractGarmentSizesFromBinary(entryBytes))
                    val (probedEntities, updatedId) = inspectAndProbeXggtEntry(entryBytes, entry.name, nextId)
                    nextId = updatedId
                    if (probedEntities.isNotEmpty()) {
                        allEntities.addAll(probedEntities)
                        parsedEntryCount++
                    }
                    continue
                }

                if (nameLower.endsWith(".dxf")) {
                    val (subModel, updatedId) = parseBytes(
                        bytes = entryBytes,
                        startId = nextId,
                        layerPrefix = shortLayer,
                        sourceZipEntry = entry.name
                    )
                    nextId = updatedId
                    if (subModel.entities.isNotEmpty()) {
                        allEntities.addAll(subModel.entities)
                        parsedEntryCount++
                    }
                } else {
                    val (gbrEntities, updatedId) = parseGerberAsciiEntry(
                        bytes = entryBytes,
                        entryName = entry.name,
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

        val ownedEntities = assignPieceOwnershipOnLoad(allEntities)
        val sizeList = extractedSizes.toList()
        val isProprietary = proprietaryTmpCount > 0 && ownedEntities.isEmpty()
        val diagNote = if (proprietaryTmpCount > 0) {
            val sizeSummary = if (sizeList.isNotEmpty()) "尺码: ${sizeList.joinToString("/")}" else "未检出明文尺码"
            "XGGT IXPORT DB5.1 专有二进制($proprietaryTmpCount 个条目)，裁片轮廓为未公开专有编码；$sizeSummary"
        } else {
            ""
        }

        val b = computeBounds(ownedEntities)
        val model = DxfModel(
            entities = ownedEntities,
            minX = b[0],
            minY = b[1],
            maxX = b[2],
            maxY = b[3],
            isBinaryDxf = false
        )
        return Triple(
            model,
            nextId,
            ZipArchiveSession(
                entries = sourceEntries,
                parsedEntryCount = parsedEntryCount,
                isProprietaryGerber = isProprietary,
                extractedSizes = sizeList,
                diagnosticNote = diagNote
            )
        )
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
                                .append(" Y").append(String.format(Locale.US, "%.3f", ent.start.y)).append("\n")
                            sb.append("LINE X").append(String.format(Locale.US, "%.3f", ent.end.x))
                                .append(" Y").append(String.format(Locale.US, "%.3f", ent.end.y)).append("\n")
                        }
                        is DxfEntity.PolylineEntity -> {
                            if (ent.points.size >= 2) {
                                sb.append("MOVE X").append(String.format(Locale.US, "%.3f", ent.points.first().x))
                                    .append(" Y").append(String.format(Locale.US, "%.3f", ent.points.first().y)).append("\n")
                                for (i in 1 until ent.points.size) {
                                    val pt = ent.points[i]
                                    sb.append("LINE X").append(String.format(Locale.US, "%.3f", pt.x))
                                        .append(" Y").append(String.format(Locale.US, "%.3f", pt.y)).append("\n")
                                }
                                if (ent.closed) {
                                    val first = ent.points.first()
                                    sb.append("LINE X").append(String.format(Locale.US, "%.3f", first.x))
                                        .append(" Y").append(String.format(Locale.US, "%.3f", first.y)).append("\n")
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

    fun exportDxf(model: DxfModel, currentUnit: LengthUnit, out: OutputStream) {
        val mmRatio = currentUnit.mmFactor
        val mmModel = scaleModel(model, mmRatio)
        val sb = StringBuilder()
        fun pair(code: Int, value: Any) {
            sb.append(code).append("\n").append(value).append("\n")
        }

        pair(0, "SECTION")
        pair(2, "HEADER")
        pair(9, "\$INSUNITS")
        pair(70, 4)
        pair(0, "ENDSEC")

        pair(0, "SECTION")
        pair(2, "ENTITIES")

        for (ent in mmModel.entities) {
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
            val customColor = ent.colorArgb
            val customW = ent.strokeWidthPx
            if (customColor != null || customW != null) {
                return Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = customColor ?: android.graphics.Color.BLACK
                    style = Paint.Style.STROKE
                    strokeWidth = ((customW ?: 2.2f) * 0.45f).coerceAtLeast(0.75f)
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

private fun closestPointOnSegment(p: Pt2D, a: Pt2D, b: Pt2D): Pt2D {
    val vx = b.x - a.x
    val vy = b.y - a.y
    val wx = p.x - a.x
    val wy = p.y - a.y
    val lenSq = vx * vx + vy * vy
    if (lenSq <= 1e-6f) return a
    val t = ((wx * vx + wy * vy) / lenSq).coerceIn(0f, 1f)
    return Pt2D(a.x + t * vx, a.y + t * vy)
}

private fun snapOntoEndpointsOnly(
    worldTap: Pt2D,
    entities: List<DxfEntity>,
    snapRadiusWorld: Float
): Pair<Pt2D, Boolean> {
    var bestPt = worldTap
    var bestDist = snapRadiusWorld

    fun consider(cand: Pt2D) {
        val d = hypot(worldTap.x - cand.x, worldTap.y - cand.y)
        if (d < bestDist) {
            bestDist = d
            bestPt = cand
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
                ent.centerPoint?.let(::consider)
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

private fun snapOntoEntityCurves(
    worldTap: Pt2D,
    entities: List<DxfEntity>,
    snapRadiusWorld: Float
): Pair<Pt2D, Boolean> {
    var bestPt = worldTap
    var bestDist = snapRadiusWorld

    fun consider(cand: Pt2D) {
        val d = hypot(worldTap.x - cand.x, worldTap.y - cand.y)
        if (d < bestDist) {
            bestDist = d
            bestPt = cand
        }
    }

    for (ent in entities) {
        when (ent) {
            is DxfEntity.LineEntity -> {
                consider(ent.start)
                consider(ent.end)
                consider(closestPointOnSegment(worldTap, ent.start, ent.end))
            }
            is DxfEntity.PolylineEntity -> {
                if (ent.points.size >= 2) {
                    for (i in 0 until ent.points.size - 1) {
                        consider(ent.points[i])
                        consider(closestPointOnSegment(worldTap, ent.points[i], ent.points[i + 1]))
                    }
                    consider(ent.points.last())
                    if (ent.closed) {
                        consider(closestPointOnSegment(worldTap, ent.points.last(), ent.points.first()))
                    }
                }
                for (cp in ent.controlPoints) consider(cp)
                ent.centerPoint?.let(::consider)
            }
            is DxfEntity.CircleEntity -> {
                consider(ent.center)
                val ang = atan2((worldTap.y - ent.center.y).toDouble(), (worldTap.x - ent.center.x).toDouble())
                consider(
                    Pt2D(
                        x = (ent.center.x + ent.radius * cos(ang)).toFloat(),
                        y = (ent.center.y + ent.radius * sin(ang)).toFloat()
                    )
                )
            }
            is DxfEntity.ArcEntity -> {
                consider(ent.center)
                val sRad = ent.startAngleDeg * (PI / 180.0).toFloat()
                val eRad = ent.endAngleDeg * (PI / 180.0).toFloat()
                consider(Pt2D(ent.center.x + ent.radius * cos(sRad), ent.center.y + ent.radius * sin(sRad)))
                consider(Pt2D(ent.center.x + ent.radius * cos(eRad), ent.center.y + ent.radius * sin(eRad)))
                val ang = atan2((worldTap.y - ent.center.y).toDouble(), (worldTap.x - ent.center.x).toDouble())
                consider(
                    Pt2D(
                        x = (ent.center.x + ent.radius * cos(ang)).toFloat(),
                        y = (ent.center.y + ent.radius * sin(ang)).toFloat()
                    )
                )
            }
            is DxfEntity.TextEntity -> Unit
        }
    }

    return bestPt to (bestDist < snapRadiusWorld)
}

private fun polylineLength(pts: List<Pt2D>, closed: Boolean): Float {
    if (pts.size < 2) return 0f
    var total = 0f
    for (i in 0 until pts.size - 1) {
        total += hypot(pts[i + 1].x - pts[i].x, pts[i + 1].y - pts[i].y)
    }
    if (closed) {
        total += hypot(pts.first().x - pts.last().x, pts.first().y - pts.last().y)
    }
    return total
}

private fun buildWholePolylinePath(pts: List<Pt2D>, closed: Boolean): List<Pt2D> {
    if (pts.size < 2) return emptyList()
    return if (closed) pts + pts.first() else pts.toList()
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
                        segIndex = -1,
                        pathPoints = listOf(ent.start, ent.end),
                        length = hypot(ent.end.x - ent.start.x, ent.end.y - ent.start.y),
                        isWholeCurve = true
                    )
                }
            }
            is DxfEntity.PolylineEntity -> {
                if (ent.points.size >= 2) {
                    var minSegDist = Float.POSITIVE_INFINITY
                    for (i in 0 until ent.points.size - 1) {
                        minSegDist = min(minSegDist, distToSegment(worldPt, ent.points[i], ent.points[i + 1]))
                    }
                    if (ent.closed) {
                        minSegDist = min(minSegDist, distToSegment(worldPt, ent.points.last(), ent.points.first()))
                    }
                    if (minSegDist < bestDist) {
                        bestDist = minSegDist
                        val wholePts = buildWholePolylinePath(ent.points, ent.closed)
                        bestRef = MeasuredSegmentRef(
                            entityId = ent.id,
                            segIndex = -1,
                            pathPoints = wholePts,
                            length = polylineLength(ent.points, ent.closed),
                            labelPrefix = if (ent.closed) "周长 " else "线长 ",
                            isWholeCurve = true
                        )
                    }
                }
            }
            is DxfEntity.ArcEntity -> {
                val radialDist = abs(hypot(worldPt.x - ent.center.x, worldPt.y - ent.center.y) - ent.radius)
                if (radialDist < bestDist) {
                    bestDist = radialDist
                    val sweepDeg = (ent.endAngleDeg - ent.startAngleDeg).let { diff ->
                        val norm = diff % 360f
                        if (norm <= 0f) norm + 360f else norm
                    }
                    val steps = 28
                    val arcPts = (0..steps).map { i ->
                        val deg = ent.startAngleDeg + sweepDeg * (i.toFloat() / steps.toFloat())
                        val rad = Math.toRadians(deg.toDouble())
                        Pt2D(
                            (ent.center.x + ent.radius * cos(rad)).toFloat(),
                            (ent.center.y + ent.radius * sin(rad)).toFloat()
                        )
                    }
                    bestRef = MeasuredSegmentRef(
                        entityId = ent.id,
                        segIndex = -1,
                        pathPoints = arcPts,
                        length = (ent.radius * Math.toRadians(sweepDeg.toDouble())).toFloat(),
                        labelPrefix = "弧长 ",
                        isWholeCurve = true
                    )
                }
            }
            is DxfEntity.CircleEntity -> {
                val radialDist = abs(hypot(worldPt.x - ent.center.x, worldPt.y - ent.center.y) - ent.radius)
                if (radialDist < bestDist) {
                    bestDist = radialDist
                    val steps = 36
                    val circlePts = (0..steps).map { i ->
                        val rad = (2.0 * PI) * (i.toDouble() / steps.toDouble())
                        Pt2D(
                            (ent.center.x + ent.radius * cos(rad)).toFloat(),
                            (ent.center.y + ent.radius * sin(rad)).toFloat()
                        )
                    }
                    bestRef = MeasuredSegmentRef(
                        entityId = ent.id,
                        segIndex = -1,
                        pathPoints = circlePts,
                        length = (2.0 * PI * ent.radius).toFloat(),
                        labelPrefix = "周长 ",
                        isWholeCurve = true
                    )
                }
            }
            else -> Unit
        }
    }
    return bestRef
}

private fun findAreaAtTap(
    worldPt: Pt2D,
    entities: List<DxfEntity>,
    unitLabel: String
): MeasuredAreaRef? {
    val closedPolys = entities.filterIsInstance<DxfEntity.PolylineEntity>()
        .filter { it.points.size >= 3 }

    var bestPoly: DxfEntity.PolylineEntity? = null
    var bestArea = Float.POSITIVE_INFINITY

    for (poly in closedPolys) {
        val inside = isPointInsidePolygon(worldPt, poly.points)
        val nearEdge = isPointNearPolygonBoundary(worldPt, poly.points, 2.0f)
        if (inside || nearEdge) {
            val a = polygonAreaAbs(poly.points)
            if (a > 1e-3f && a < bestArea) {
                bestArea = a
                bestPoly = poly
            }
        }
    }

    if (bestPoly != null) {
        val displayArea = if (unitLabel == "cm") bestArea / 100f else bestArea
        return MeasuredAreaRef(
            id = bestPoly.id,
            polygonPoints = bestPoly.points,
            area = bestArea,
            label = String.format(Locale.US, "面积 %.2f %s²", displayArea, unitLabel)
        )
    }

    for (ent in entities) {
        if (ent is DxfEntity.CircleEntity && ent.radius > 1e-3f) {
            val d = hypot(worldPt.x - ent.center.x, worldPt.y - ent.center.y)
            if (d <= ent.radius + 2.0f) {
                val rawArea = (PI * ent.radius * ent.radius).toFloat()
                val displayArea = if (unitLabel == "cm") rawArea / 100f else rawArea
                val circlePts = (0..36).map { i ->
                    val rad = (2.0 * PI) * (i.toDouble() / 36.0)
                    Pt2D((ent.center.x + ent.radius * cos(rad)).toFloat(), (ent.center.y + ent.radius * sin(rad)).toFloat())
                }
                return MeasuredAreaRef(
                    id = ent.id,
                    polygonPoints = circlePts,
                    area = rawArea,
                    label = String.format(Locale.US, "面积 %.2f %s²", displayArea, unitLabel)
                )
            }
        }
    }
    return null
}

private fun buildStyledPolylinePath(
    screenPts: List<Offset>,
    closed: Boolean,
    style: PolylineLineStyle
): Pair<Path, Path?> {
    val mainPath = Path()
    val arrowPath: Path? = if (style == PolylineLineStyle.ARROW) Path() else null
    if (screenPts.size < 2) return mainPath to null

    if (style != PolylineLineStyle.WAVE) {
        mainPath.moveTo(screenPts.first().x, screenPts.first().y)
        for (i in 1 until screenPts.size) {
            mainPath.lineTo(screenPts[i].x, screenPts[i].y)
        }
        if (closed) mainPath.close()

        if (style == PolylineLineStyle.ARROW && arrowPath != null) {
            val pStart = screenPts.first()
            val pNext = screenPts[1]
            val pEnd = if (closed) screenPts.first() else screenPts.last()
            val pPrev = if (closed) screenPts.last() else screenPts[screenPts.size - 2]

            fun addArrowHead(tip: Offset, from: Offset) {
                val dx = tip.x - from.x
                val dy = tip.y - from.y
                val len = hypot(dx, dy)
                if (len < 4f) return
                val angle = atan2(dy, dx)
                val arrowLen = 18f
                val spread = 0.45f
                val x1 = tip.x - arrowLen * cos(angle - spread)
                val y1 = tip.y - arrowLen * sin(angle - spread)
                val x2 = tip.x - arrowLen * cos(angle + spread)
                val y2 = tip.y - arrowLen * sin(angle + spread)
                arrowPath.moveTo(tip.x, tip.y)
                arrowPath.lineTo(x1, y1)
                arrowPath.moveTo(tip.x, tip.y)
                arrowPath.lineTo(x2, y2)
            }

            if (!closed) {
                addArrowHead(pStart, pNext)
                addArrowHead(pEnd, pPrev)
            } else {
                addArrowHead(pEnd, pPrev)
            }
        }
    } else {
        val ampPx = 7f
        val waveLenPx = 22f
        val segs = if (closed) {
            (0 until screenPts.size).map { i -> screenPts[i] to screenPts[(i + 1) % screenPts.size] }
        } else {
            (0 until screenPts.size - 1).map { i -> screenPts[i] to screenPts[i + 1] }
        }
        var started = false
        for ((pA, pB) in segs) {
            val dx = pB.x - pA.x
            val dy = pB.y - pA.y
            val len = hypot(dx, dy)
            if (len < 1e-3f) continue
            val ux = dx / len
            val uy = dy / len
            val nx = -uy
            val ny = ux
            val steps = max(4, (len / 4f).toInt())
            for (s in 0..steps) {
                val t = s.toFloat() / steps.toFloat()
                val distAlong = t * len
                val waveOffset = sin(distAlong / waveLenPx * 2.0 * PI).toFloat() * ampPx
                val px = pA.x + ux * distAlong + nx * waveOffset
                val py = pA.y + uy * distAlong + ny * waveOffset
                if (!started) {
                    mainPath.moveTo(px, py)
                    started = true
                } else {
                    mainPath.lineTo(px, py)
                }
            }
        }
    }

    return mainPath to arrowPath
}

private fun DrawScope.drawStyledEntityPath(
    screenPts: List<Offset>,
    closed: Boolean,
    style: PolylineLineStyle,
    strokeColor: Color,
    strokeWidth: Float,
    dashedEffect: PathEffect
) {
    if (screenPts.size < 2) return
    val (mainPath, extraPath) = buildStyledPolylinePath(screenPts, closed, style)
    val effect: PathEffect? = when (style) {
        PolylineLineStyle.DASHED -> dashedEffect
        PolylineLineStyle.SOLID, PolylineLineStyle.WAVE, PolylineLineStyle.ARROW -> null
    }
    drawPath(
        path = mainPath,
        color = strokeColor,
        style = Stroke(
            width = strokeWidth,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
            pathEffect = effect
        )
    )
    if (extraPath != null) {
        drawPath(
            path = extraPath,
            color = strokeColor,
            style = Stroke(
                width = strokeWidth,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        )
    }
}

private fun formatEntityDetail(entity: DxfEntity, unit: LengthUnit): String = when (entity) {
    is DxfEntity.LineEntity -> {
        val len = hypot(entity.end.x - entity.start.x, entity.end.y - entity.start.y)
        String.format(Locale.US, "LINE %.2f%s", len, unit.label)
    }
    is DxfEntity.PolylineEntity -> {
        val ctrlCount = if (entity.controlPoints.isNotEmpty()) entity.controlPoints.size else entity.points.size
        String.format(
            Locale.US,
            "%s %d点",
            if (entity.closed) "闭合" else "开放",
            ctrlCount
        )
    }
    is DxfEntity.CircleEntity -> {
        String.format(Locale.US, "R=%.2f%s", entity.radius, unit.label)
    }
    is DxfEntity.ArcEntity -> {
        String.format(Locale.US, "ARC R=%.2f%s", entity.radius, unit.label)
    }
    is DxfEntity.TextEntity -> {
        entity.text.replace("\n", " ")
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
    lockedPieceGroupIds: Set<Int>,
    activePieceSubMode: PieceToolSubMode,
    onSelectPieceByTap: (Pt2D) -> Unit,
    onSelectPiecePivotByTap: (Pt2D, Float) -> Unit,
    onSeamAllowanceTap: (Pt2D, Float) -> Unit,
    onSeamSecondFingerPrompt: () -> Unit,
    onPieceSecondFingerPrompt: () -> Unit,
    onSelectEntity: (Int) -> Unit,
    showTexts: Boolean,
    showPieceColorFill: Boolean,
    showEndpoints: Boolean,
    activeTool: CanvasTool,
    activeLineSubMode: LineToolSubMode,
    shapeDragStart: Pt2D?,
    shapeDragCurrent: Pt2D?,
    onShapeDragUpdate: (Pt2D?, Pt2D?) -> Unit,
    onShapeDragCommit: (Pt2D, Pt2D) -> Unit,
    onShapeSecondFingerPrompt: (Pt2D, Pt2D) -> Unit,
    onShapeInvalidArea: (Boolean) -> Unit,
    measureSubMode: MeasureSubMode,
    divideSubMode: DivideSubMode,
    pointToolSubMode: PointToolSubMode,
    selectedPointIndices: Set<Int>,
    onTogglePointSelection: (Int) -> Unit,
    onPointSecondFingerPrompt: () -> Unit,
    onTapAddControlPoint: (Pt2D) -> Unit,
    onTapRemoveControlPoint: (Pt2D, Float) -> Unit,
    activeDrawColor: Color,
    activeLineThickness: LineThicknessPreset,
    measureStart: Pt2D?,
    measureEnd: Pt2D?,
    measuredSegments: List<MeasuredSegmentRef>,
    measuredAreas: List<MeasuredAreaRef>,
    dividedMarkers: List<DividedLineMarker>,
    divideTwoPtStart: Pt2D?,
    showMeasuredLabels: Boolean,
    unitLabel: String,
    onMeasurePoint: (Pt2D, Boolean) -> Unit,
    onMeasureSegmentClick: (MeasuredSegmentRef) -> Unit,
    onMeasureAreaClick: (MeasuredAreaRef) -> Unit,
    onDivideSegmentClick: (MeasuredSegmentRef) -> Unit,
    onDivideTwoPointTap: (Pt2D, Boolean) -> Unit,
    drawPoints: List<Pt2D>,
    onDrawPoint: (Pt2D, Boolean) -> Unit,
    onEditDragStart: () -> Unit,
    onEditControlSelect: (Int) -> Unit,
    onEditControlMove: (Int, Pt2D) -> Unit,
    onEditEntityMoveDelta: (Float, Float) -> Unit,
    onToggleControlArcPoint: (Int) -> Unit,
    selectedControlIdxForArc: Int?,
    transformPivot: Pt2D?,
    alignPickMode: Boolean,
    alignPts: List<Pt2D>,
    onAlignPointPicked: (Pt2D) -> Unit,
    onPieceDragStart: () -> Unit,
    onPieceDragDelta: (Float, Float) -> Unit,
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
    val latestLockedPieceGroupIds by rememberUpdatedState(lockedPieceGroupIds)
    val latestActivePieceSubMode by rememberUpdatedState(activePieceSubMode)
    val latestActiveTool by rememberUpdatedState(activeTool)
    val latestActiveLineSubMode by rememberUpdatedState(activeLineSubMode)
    val latestMeasureSubMode by rememberUpdatedState(measureSubMode)
    val latestDivideSubMode by rememberUpdatedState(divideSubMode)
    val latestPointToolSubMode by rememberUpdatedState(pointToolSubMode)
    val latestSelectedPointIndices by rememberUpdatedState(selectedPointIndices)
    val latestActiveControlIdx by rememberUpdatedState(activeControlIdx)
    val latestAlignPickMode by rememberUpdatedState(alignPickMode)
    val latestOnSelectPieceByTap by rememberUpdatedState(onSelectPieceByTap)
    val latestOnSelectPiecePivotByTap by rememberUpdatedState(onSelectPiecePivotByTap)
    val latestOnSeamAllowanceTap by rememberUpdatedState(onSeamAllowanceTap)
    val latestOnSeamSecondFingerPrompt by rememberUpdatedState(onSeamSecondFingerPrompt)
    val latestOnPieceSecondFingerPrompt by rememberUpdatedState(onPieceSecondFingerPrompt)
    val latestOnEditDragStart by rememberUpdatedState(onEditDragStart)
    val latestOnEditControlSelect by rememberUpdatedState(onEditControlSelect)
    val latestOnEditControlMove by rememberUpdatedState(onEditControlMove)
    val latestOnEditEntityMoveDelta by rememberUpdatedState(onEditEntityMoveDelta)
    val latestOnToggleControlArcPoint by rememberUpdatedState(onToggleControlArcPoint)
    val latestOnTogglePointSelection by rememberUpdatedState(onTogglePointSelection)
    val latestOnPointSecondFingerPrompt by rememberUpdatedState(onPointSecondFingerPrompt)
    val latestOnTapAddControlPoint by rememberUpdatedState(onTapAddControlPoint)
    val latestOnTapRemoveControlPoint by rememberUpdatedState(onTapRemoveControlPoint)
    val latestOnAlignPointPicked by rememberUpdatedState(onAlignPointPicked)
    val latestOnPieceDragStart by rememberUpdatedState(onPieceDragStart)
    val latestOnPieceDragDelta by rememberUpdatedState(onPieceDragDelta)
    val latestOnShapeDragUpdate by rememberUpdatedState(onShapeDragUpdate)
    val latestOnShapeDragCommit by rememberUpdatedState(onShapeDragCommit)
    val latestOnShapeSecondFingerPrompt by rememberUpdatedState(onShapeSecondFingerPrompt)
    val latestOnShapeInvalidArea by rememberUpdatedState(onShapeInvalidArea)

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
            textSize = 30f
            color = android.graphics.Color.parseColor("#34D399")
        }
    }
    val areaLabelPaint = remember {
        Paint().apply {
            isAntiAlias = true
            textSize = 30f
            color = android.graphics.Color.parseColor("#38BDF8")
        }
    }
    val divideOrangePaint = remember {
        Paint().apply {
            isAntiAlias = true
            textSize = 28f
            color = android.graphics.Color.parseColor("#FB923C")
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

    fun worldToScreen(pt: Pt2D, curScale: Float = scale, curPan: Offset = pan): Offset = Offset(
        x = pt.x * curScale + curPan.x,
        y = -pt.y * curScale + curPan.y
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
                    val curLockedGroup = latestLockedPieceGroupIds
                    val curLineSubMode = latestActiveLineSubMode
                    val curPieceSubMode = latestActivePieceSubMode

                    var handledByMode = false

                    val isLineShapeSubMode = curTool == CanvasTool.LINE_TOOL &&
                        (curLineSubMode == LineToolSubMode.RECTANGLE ||
                            curLineSubMode == LineToolSubMode.CIRCLE ||
                            curLineSubMode == LineToolSubMode.POLYGON)

                    val isPieceShapeSubMode = curTool == CanvasTool.PIECE_TOOL &&
                        (curPieceSubMode == PieceToolSubMode.PIECE_RECTANGLE ||
                            curPieceSubMode == PieceToolSubMode.PIECE_CIRCLE ||
                            curPieceSubMode == PieceToolSubMode.PIECE_POLYGON)

                    if ((isLineShapeSubMode || isPieceShapeSubMode) && curModel != null) {
                        val snapRadiusWorld = 44f / max(latestScale, 1e-4f)
                        val rawStart = screenToWorld(down.position, latestScale, latestPan)
                        val pStart = if (isLineShapeSubMode) {
                            snapOntoEntityCurves(rawStart, curModel.entities, snapRadiusWorld).first
                        } else {
                            rawStart
                        }

                        val startValid = if (isLineShapeSubMode) {
                            findContainingPieceAtPoint(pStart, curModel.entities, 2.5f) != null
                        } else {
                            !isPointInsideAnyPieceOrSeam(pStart, curModel.entities, 2.5f)
                        }

                        if (!startValid) {
                            latestOnShapeInvalidArea(isPieceShapeSubMode)
                        } else {
                            handledByMode = true
                            var pCur = pStart
                            var triggeredDialog = false
                            latestOnShapeDragUpdate(pStart, pCur)
                            down.consume()

                            do {
                                val event = awaitPointerEvent()
                                val pressedChanges = event.changes.filter { it.pressed }
                                if (pressedChanges.size >= 2 && !triggeredDialog) {
                                    triggeredDialog = true
                                    latestOnShapeDragUpdate(null, null)
                                    latestOnShapeSecondFingerPrompt(pStart, pCur)
                                    event.changes.forEach { it.consume() }
                                    break
                                }
                                val ch = pressedChanges.firstOrNull()
                                if (ch != null) {
                                    pCur = screenToWorld(ch.position, latestScale, latestPan)
                                    latestOnShapeDragUpdate(pStart, pCur)
                                    ch.consume()
                                }
                            } while (event.changes.any { it.pressed })

                            if (!triggeredDialog) {
                                latestOnShapeDragUpdate(null, null)
                                val distMoved = hypot(pCur.x - pStart.x, pCur.y - pStart.y)
                                val minMoveWorld = 10f / max(latestScale, 1e-4f)
                                if (distMoved >= minMoveWorld) {
                                    latestOnShapeDragCommit(pStart, pCur)
                                } else {
                                    latestOnShapeSecondFingerPrompt(pStart, Pt2D(pStart.x + 50f, pStart.y - 50f))
                                }
                            }
                        }
                    } else if (curTool == CanvasTool.PIECE_TOOL && curPieceSubMode == PieceToolSubMode.SEAM_ALLOWANCE && curModel != null) {
                        val downPos = down.position
                        var movedSingleFinger = false
                        var triggeredSecondFinger = false
                        val touchSlop = viewConfiguration.touchSlop

                        do {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.size >= 2 && !movedSingleFinger) {
                                triggeredSecondFinger = true
                                latestOnSeamSecondFingerPrompt()
                                event.changes.forEach { it.consume() }
                                break
                            }
                            val ch = pressed.firstOrNull()
                            if (ch != null && (ch.position - downPos).getDistance() > touchSlop) {
                                movedSingleFinger = true
                                break
                            }
                        } while (event.changes.any { it.pressed })

                        if (triggeredSecondFinger) {
                            handledByMode = true
                        }
                    } else if (curTool == CanvasTool.LINE_TOOL && curLineSubMode == LineToolSubMode.MOVE_LINE && curModel != null && curSelectedId >= 0) {
                        val selectedEnt = curModel.entities.firstOrNull { it.id == curSelectedId }
                        if (selectedEnt != null) {
                            val downWorld = screenToWorld(down.position, latestScale, latestPan)
                            val hitToleranceWorld = 38f / max(latestScale, 1e-4f)
                            val hitSeg = findNearestSegment(downWorld, listOf(selectedEnt), hitToleranceWorld)
                            if (hitSeg != null) {
                                handledByMode = true
                                latestOnEditDragStart()
                                down.consume()
                                var prevWorld = downWorld
                                do {
                                    val event = awaitPointerEvent()
                                    if (event.changes.count { it.pressed } >= 2) break
                                    val ch = event.changes.firstOrNull()
                                    if (ch != null && ch.pressed) {
                                        val curWorld = screenToWorld(ch.position, latestScale, latestPan)
                                        val wdx = curWorld.x - prevWorld.x
                                        val wdy = curWorld.y - prevWorld.y
                                        if (abs(wdx) > 1e-5f || abs(wdy) > 1e-5f) {
                                            latestOnEditEntityMoveDelta(wdx, wdy)
                                            prevWorld = curWorld
                                        }
                                        ch.consume()
                                    }
                                } while (event.changes.any { it.pressed })
                            }
                        }
                    } else if (curTool == CanvasTool.POINT_TOOL && curModel != null && latestPointToolSubMode == PointToolSubMode.MOVE_POINTS) {
                        val selectedPoly = curModel.entities.firstOrNull {
                            it.id == curSelectedId && it is DxfEntity.PolylineEntity
                        } as? DxfEntity.PolylineEntity
                        val curPtSelection = latestSelectedPointIndices

                        if (selectedPoly != null && curPtSelection.isNotEmpty()) {
                            var triggeredSecondFinger = false
                            val downPos = down.position
                            var movedSingleFinger = false
                            val touchSlop = viewConfiguration.touchSlop

                            do {
                                val event = awaitPointerEvent()
                                val pressed = event.changes.filter { it.pressed }
                                if (pressed.size >= 2 && !movedSingleFinger) {
                                    triggeredSecondFinger = true
                                    latestOnPointSecondFingerPrompt()
                                    event.changes.forEach { it.consume() }
                                    break
                                }
                                val ch = pressed.firstOrNull()
                                if (ch != null && (ch.position - downPos).getDistance() > touchSlop) {
                                    movedSingleFinger = true
                                    break
                                }
                            } while (event.changes.any { it.pressed })

                            if (triggeredSecondFinger) {
                                handledByMode = true
                            }
                        }
                    } else if (curTool == CanvasTool.POINT_TOOL && curModel != null && latestPointToolSubMode == PointToolSubMode.NONE) {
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
                            val handleRadiusWorld = 54f / max(latestScale, 1e-4f)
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
                                handledByMode = true
                                activeControlIdx = bestIdx
                                latestOnEditControlSelect(bestIdx)
                                latestOnEditDragStart()
                                down.consume()

                                do {
                                    val event = awaitPointerEvent()
                                    if (event.changes.count { it.pressed } >= 2) break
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
                    } else if (curTool == CanvasTool.PIECE_TOOL && !latestAlignPickMode && curModel != null) {
                        val downWorld = screenToWorld(down.position, latestScale, latestPan)
                        val effectiveGroup = if (curLockedGroup.isNotEmpty()) {
                            curLockedGroup
                        } else if (curSelectedId >= 0) {
                            setOf(curSelectedId)
                        } else {
                            emptySet()
                        }

                        if (effectiveGroup.isNotEmpty() && (curPieceSubMode == PieceToolSubMode.ROTATE_PIECE || curPieceSubMode == PieceToolSubMode.FLIP_PIECE)) {
                            val downPos = down.position
                            var movedSingleFinger = false
                            var triggeredSecondFinger = false
                            val touchSlop = viewConfiguration.touchSlop

                            do {
                                val event = awaitPointerEvent()
                                val pressed = event.changes.filter { it.pressed }
                                if (pressed.size >= 2 && !movedSingleFinger) {
                                    triggeredSecondFinger = true
                                    latestOnPieceSecondFingerPrompt()
                                    event.changes.forEach { it.consume() }
                                    break
                                }
                                val ch = pressed.firstOrNull()
                                if (ch != null && (ch.position - downPos).getDistance() > touchSlop) {
                                    movedSingleFinger = true
                                    break
                                }
                            } while (event.changes.any { it.pressed })

                            if (triggeredSecondFinger) {
                                handledByMode = true
                            }
                        } else if (effectiveGroup.isNotEmpty() && curPieceSubMode == PieceToolSubMode.SELECT_PIECE) {
                            val groupEntities = curModel.entities.filter { it.id in effectiveGroup }
                            val hitToleranceWorld = 34f / max(latestScale, 1e-4f)
                            val insideSelectedPiece = groupEntities.any { ent ->
                                ent is DxfEntity.PolylineEntity && ent.points.size >= 3 && isOuterSolidEntity(ent) &&
                                    (isPointInsidePolygon(downWorld, ent.points) || isPointNearPolygonBoundary(downWorld, ent.points, hitToleranceWorld))
                            }
                            val nearSelectedEdge = findNearestSegment(downWorld, groupEntities, hitToleranceWorld) != null

                            val downPos = down.position
                            val touchSlop = viewConfiguration.touchSlop
                            var startedSingleDrag = false
                            var triggeredSecondFinger = false
                            var prevWorld = downWorld

                            do {
                                val event = awaitPointerEvent()
                                val pressed = event.changes.filter { it.pressed }
                                if (pressed.size >= 2 && !startedSingleDrag) {
                                    triggeredSecondFinger = true
                                    latestOnPieceSecondFingerPrompt()
                                    event.changes.forEach { it.consume() }
                                    break
                                }
                                val ch = pressed.firstOrNull()
                                if (ch != null && (insideSelectedPiece || nearSelectedEdge)) {
                                    if (!startedSingleDrag && (ch.position - downPos).getDistance() > touchSlop) {
                                        startedSingleDrag = true
                                        latestOnPieceDragStart()
                                    }
                                    if (startedSingleDrag) {
                                        val curWorld = screenToWorld(ch.position, latestScale, latestPan)
                                        val wdx = curWorld.x - prevWorld.x
                                        val wdy = curWorld.y - prevWorld.y
                                        if (abs(wdx) > 1e-5f || abs(wdy) > 1e-5f) {
                                            latestOnPieceDragDelta(wdx, wdy)
                                            prevWorld = curWorld
                                        }
                                        ch.consume()
                                    }
                                } else if (ch != null && !insideSelectedPiece && !nearSelectedEdge && (ch.position - downPos).getDistance() > touchSlop) {
                                    break
                                }
                            } while (event.changes.any { it.pressed })

                            if (triggeredSecondFinger || startedSingleDrag) {
                                handledByMode = true
                            }
                        }
                    }

                    if (!handledByMode) {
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
                    }
                }
            }
            .pointerInput(model, scale, pan, activeTool, activePieceSubMode, activeLineSubMode, measureSubMode, divideSubMode, pointToolSubMode, selectedPointIndices, showTexts, drawPoints, measureStart, measureEnd, measuredSegments, measuredAreas, showMeasuredLabels, alignPickMode, alignPts, lockedPieceGroupIds, activeDrawColor, activeLineThickness) {
                detectTapGestures(
                    onDoubleTap = { tapPos ->
                        val currentModel = model ?: return@detectTapGestures
                        if (activeTool == CanvasTool.POINT_TOOL && pointToolSubMode == PointToolSubMode.NONE) {
                            val selectedPoly = currentModel.entities.firstOrNull {
                                it.id == selectedId && it is DxfEntity.PolylineEntity
                            } as? DxfEntity.PolylineEntity ?: return@detectTapGestures
                            val handles = if (selectedPoly.controlPoints.isNotEmpty()) {
                                selectedPoly.controlPoints
                            } else {
                                selectedPoly.points
                            }
                            val worldTap = screenToWorld(tapPos)
                            val handleRadiusWorld = 54f / max(scale, 1e-4f)
                            var bestIdx = -1
                            var bestD = handleRadiusWorld
                            handles.forEachIndexed { idx, hp ->
                                val d = hypot(worldTap.x - hp.x, worldTap.y - hp.y)
                                if (d < bestD) {
                                    bestD = d
                                    bestIdx = idx
                                }
                            }
                            if (bestIdx >= 0) {
                                onToggleControlArcPoint(bestIdx)
                            }
                        }
                    },
                    onTap = { tapPos ->
                        val currentModel = model ?: return@detectTapGestures
                        val rawWorldTap = screenToWorld(tapPos)
                        val snapRadiusWorld = 48f / max(scale, 1e-4f)
                        val hitToleranceWorld = 24f / max(scale, 1e-4f)

                        if (activeTool == CanvasTool.PIECE_TOOL) {
                            when {
                                alignPickMode -> {
                                    val (snapped, _) = snapOntoEntityCurves(rawWorldTap, currentModel.entities, snapRadiusWorld)
                                    onAlignPointPicked(snapped)
                                }
                                activePieceSubMode == PieceToolSubMode.ROTATE_PIECE -> {
                                    onSelectPiecePivotByTap(rawWorldTap, snapRadiusWorld)
                                }
                                activePieceSubMode == PieceToolSubMode.SEAM_ALLOWANCE -> {
                                    onSeamAllowanceTap(rawWorldTap, hitToleranceWorld)
                                }
                                else -> {
                                    onSelectPieceByTap(rawWorldTap)
                                }
                            }
                            return@detectTapGestures
                        }

                        if (activeTool == CanvasTool.LINE_TOOL && activeLineSubMode == LineToolSubMode.DIVIDE) {
                            when (latestDivideSubMode) {
                                DivideSubMode.TWO_POINTS -> {
                                    val (snapped, hitSnap) = snapOntoEntityCurves(rawWorldTap, currentModel.entities, snapRadiusWorld)
                                    onDivideTwoPointTap(snapped, hitSnap)
                                }
                                DivideSubMode.ON_LINE -> {
                                    val segHit = findNearestSegment(rawWorldTap, currentModel.entities, hitToleranceWorld)
                                    if (segHit != null) {
                                        onDivideSegmentClick(segHit)
                                    }
                                }
                            }
                            return@detectTapGestures
                        }

                        if (activeTool == CanvasTool.MEASURE) {
                            when (measureSubMode) {
                                MeasureSubMode.TWO_POINTS -> {
                                    val (snapped, hitSnap) = snapOntoEntityCurves(rawWorldTap, currentModel.entities, snapRadiusWorld)
                                    onMeasurePoint(snapped, hitSnap)
                                }
                                MeasureSubMode.LINE -> {
                                    val segHit = findNearestSegment(rawWorldTap, currentModel.entities, hitToleranceWorld)
                                    if (segHit != null) {
                                        onMeasureSegmentClick(segHit)
                                    }
                                }
                                MeasureSubMode.AREA -> {
                                    val areaHit = findAreaAtTap(rawWorldTap, currentModel.entities, unitLabel)
                                    if (areaHit != null) {
                                        onMeasureAreaClick(areaHit)
                                    }
                                }
                            }
                            return@detectTapGestures
                        }

                        if (activeTool == CanvasTool.LINE_TOOL && activeLineSubMode == LineToolSubMode.POLYLINE) {
                            val (snapped, hitSnap) = snapOntoEntityCurves(rawWorldTap, currentModel.entities, snapRadiusWorld)
                            onDrawPoint(snapped, hitSnap)
                            return@detectTapGestures
                        }

                        if (activeTool == CanvasTool.POINT_TOOL) {
                            val selectedPoly = currentModel.entities.firstOrNull {
                                it.id == selectedId && it is DxfEntity.PolylineEntity
                            } as? DxfEntity.PolylineEntity

                            when (pointToolSubMode) {
                                PointToolSubMode.ADD_BY_TAP -> {
                                    latestOnTapAddControlPoint(rawWorldTap)
                                    return@detectTapGestures
                                }
                                PointToolSubMode.REMOVE_BY_TAP -> {
                                    val removeRadiusWorld = 56f / max(scale, 1e-4f)
                                    latestOnTapRemoveControlPoint(rawWorldTap, removeRadiusWorld)
                                    return@detectTapGestures
                                }
                                PointToolSubMode.MOVE_POINTS -> {
                                    if (selectedPoly != null) {
                                        val handles = if (selectedPoly.controlPoints.isNotEmpty()) {
                                            selectedPoly.controlPoints
                                        } else {
                                            selectedPoly.points
                                        }
                                        val handleRadiusWorld = 54f / max(scale, 1e-4f)
                                        var bestIdx = -1
                                        var bestD = handleRadiusWorld
                                        handles.forEachIndexed { idx, hp ->
                                            val d = hypot(rawWorldTap.x - hp.x, rawWorldTap.y - hp.y)
                                            if (d < bestD) {
                                                bestD = d
                                                bestIdx = idx
                                            }
                                        }
                                        if (bestIdx >= 0) {
                                            latestOnTogglePointSelection(bestIdx)
                                            return@detectTapGestures
                                        }
                                    }
                                }
                                PointToolSubMode.NONE -> {
                                    if (selectedPoly != null) {
                                        val handles = if (selectedPoly.controlPoints.isNotEmpty()) {
                                            selectedPoly.controlPoints
                                        } else {
                                            selectedPoly.points
                                        }
                                        val handleRadiusWorld = 54f / max(scale, 1e-4f)
                                        var bestIdx = -1
                                        var bestD = handleRadiusWorld
                                        handles.forEachIndexed { idx, hp ->
                                            val d = hypot(rawWorldTap.x - hp.x, rawWorldTap.y - hp.y)
                                            if (d < bestD) {
                                                bestD = d
                                                bestIdx = idx
                                            }
                                        }
                                        if (bestIdx >= 0) {
                                            onEditControlSelect(bestIdx)
                                            return@detectTapGestures
                                        }
                                    }
                                }
                            }
                        }

                        var bestId = -1
                        var bestDist = hitToleranceWorld

                        for (ent in currentModel.entities) {
                            if (ent is DxfEntity.TextEntity && !showTexts) continue
                            val d = when (ent) {
                                is DxfEntity.LineEntity -> distToSegment(rawWorldTap, ent.start, ent.end)
                                is DxfEntity.PolylineEntity -> {
                                    if (ent.points.size < 2) {
                                        Float.POSITIVE_INFINITY
                                    } else {
                                        var minSegDist = Float.POSITIVE_INFINITY
                                        for (i in 0 until ent.points.size - 1) {
                                            minSegDist = min(
                                                minSegDist,
                                                distToSegment(rawWorldTap, ent.points[i], ent.points[i + 1])
                                            )
                                        }
                                        if (ent.closed) {
                                            minSegDist = min(
                                                minSegDist,
                                                distToSegment(rawWorldTap, ent.points.last(), ent.points.first())
                                            )
                                        }
                                        minSegDist
                                    }
                                }
                                is DxfEntity.CircleEntity -> {
                                    abs(hypot(rawWorldTap.x - ent.center.x, rawWorldTap.y - ent.center.y) - ent.radius)
                                }
                                is DxfEntity.ArcEntity -> {
                                    abs(hypot(rawWorldTap.x - ent.center.x, rawWorldTap.y - ent.center.y) - ent.radius)
                                }
                                is DxfEntity.TextEntity -> {
                                    hypot(rawWorldTap.x - ent.position.x, rawWorldTap.y - ent.position.y)
                                }
                            }

                            if (d < bestDist) {
                                bestDist = d
                                bestId = ent.id
                            }
                        }

                        onSelectEntity(bestId)
                    }
                )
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
            val activePieceIds: Set<Int> = if (activeTool == CanvasTool.PIECE_TOOL && (selectedId >= 0 || lockedPieceGroupIds.isNotEmpty())) {
                if (lockedPieceGroupIds.isNotEmpty()) lockedPieceGroupIds else setOf(selectedId)
            } else {
                emptySet()
            }

            if (showPieceColorFill) {
                var pieceColorIndex = 0
                for (ent in currentModel.entities) {
                    if (ent is DxfEntity.PolylineEntity && ent.points.size >= 3 && isOuterSolidEntity(ent)) {
                        val fillColor = PIECE_FILL_PALETTE_40[pieceColorIndex % PIECE_FILL_PALETTE_40.size]
                        pieceColorIndex++
                        val fillPath = Path()
                        val firstS = worldToScreen(ent.points.first())
                        fillPath.moveTo(firstS.x, firstS.y)
                        for (i in 1 until ent.points.size) {
                            val sp = worldToScreen(ent.points[i])
                            fillPath.lineTo(sp.x, sp.y)
                        }
                        fillPath.close()
                        drawPath(path = fillPath, color = fillColor)
                    }
                }
            }

            for (ent in currentModel.entities) {
                val isSelected = ent.id == selectedId || (activeTool == CanvasTool.PIECE_TOOL && ent.id in activePieceIds)
                val customColor = ent.colorArgb?.let { Color(it) }

                val strokeColor = when {
                    isSelected -> Color(0xFFFACC15)
                    customColor != null -> customColor
                    else -> Color(0xFF38BDF8)
                }
                val baseW = ent.strokeWidthPx ?: if (customColor != null) 3.2f else 2.2f
                val strokeWidth = if (isSelected) max(baseW + 1.8f, 4.5f) else baseW
                val fallbackDash: PathEffect? = if (ent.isInternal && (customColor == null || isSelected)) dashedEffect else null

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
                    drawStyledEntityPath(
                        screenPts = listOf(p1, p2),
                        closed = false,
                        style = ent.lineStyle,
                        strokeColor = strokeColor,
                        strokeWidth = strokeWidth,
                        dashedEffect = dashedEffect
                    )
                    if (showEndpoints) {
                        drawCircle(color = Color(0xFFF97316), radius = 5.5f, center = p1)
                        drawCircle(color = Color.White, radius = 5.5f, center = p1, style = Stroke(width = 1.5f))
                        drawCircle(color = Color(0xFFF97316), radius = 5.5f, center = p2)
                        drawCircle(color = Color.White, radius = 5.5f, center = p2, style = Stroke(width = 1.5f))
                    } else if (isSelected && activeTool != CanvasTool.PIECE_TOOL) {
                        drawCircle(color = Color(0xFFFB923C), radius = 7f, center = p1)
                        drawCircle(color = Color(0xFFFB923C), radius = 7f, center = p2)
                    }
                } else if (ent is DxfEntity.PolylineEntity) {
                    if (ent.points.size >= 2) {
                        val screenPts = ent.points.map(::worldToScreen)
                        drawStyledEntityPath(
                            screenPts = screenPts,
                            closed = ent.closed,
                            style = ent.lineStyle,
                            strokeColor = strokeColor,
                            strokeWidth = strokeWidth,
                            dashedEffect = dashedEffect
                        )
                        if (showEndpoints) {
                            val epList = if (ent.closed) listOf(screenPts.first()) else listOf(screenPts.first(), screenPts.last())
                            epList.forEach { ep ->
                                drawCircle(color = Color(0xFFF97316), radius = 5.5f, center = ep)
                                drawCircle(color = Color.White, radius = 5.5f, center = ep, style = Stroke(width = 1.5f))
                            }
                        }
                    }
                    ent.centerPoint?.let { cp ->
                        val cScr = worldToScreen(cp)
                        drawCircle(color = strokeColor, radius = 5f, center = cScr)
                        drawLine(
                            color = strokeColor,
                            start = Offset(cScr.x - 10f, cScr.y),
                            end = Offset(cScr.x + 10f, cScr.y),
                            strokeWidth = 2f
                        )
                        drawLine(
                            color = strokeColor,
                            start = Offset(cScr.x, cScr.y - 10f),
                            end = Offset(cScr.x, cScr.y + 10f),
                            strokeWidth = 2f
                        )
                    }
                    if (ent.id == selectedId && activeTool == CanvasTool.POINT_TOOL) {
                        val handles = if (ent.controlPoints.isNotEmpty()) ent.controlPoints else ent.points
                        handles.forEachIndexed { idx, hp ->
                            val sp = worldToScreen(hp)
                            val isMultiChosen = pointToolSubMode == PointToolSubMode.MOVE_POINTS && idx in selectedPointIndices
                            val isAct = idx == activeControlIdx || idx == selectedControlIdxForArc || isMultiChosen
                            val isArcPt = ent.arcControlFlags.getOrElse(idx) { false }
                            val ringColor = when {
                                isMultiChosen -> Color(0xFF22D3EE)
                                isArcPt -> Color(0xFFF472B6)
                                isAct -> Color(0xFF38BDF8)
                                else -> Color(0xFFFACC15)
                            }
                            drawCircle(
                                color = ringColor,
                                radius = if (isAct) 16f else 13f,
                                center = sp
                            )
                            if (isArcPt || isAct) {
                                drawCircle(
                                    color = Color.White,
                                    radius = if (isAct) 16f else 13f,
                                    center = sp,
                                    style = Stroke(width = 2.5f)
                                )
                            }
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
                    val circleEffect = if (ent.lineStyle == PolylineLineStyle.DASHED) dashedEffect else fallbackDash
                    drawCircle(
                        color = strokeColor,
                        radius = rPx,
                        center = c,
                        style = Stroke(width = strokeWidth, pathEffect = circleEffect)
                    )
                    drawCircle(color = strokeColor, radius = 5f, center = c)
                    drawLine(
                        color = strokeColor,
                        start = Offset(c.x - 10f, c.y),
                        end = Offset(c.x + 10f, c.y),
                        strokeWidth = 2f
                    )
                    drawLine(
                        color = strokeColor,
                        start = Offset(c.x, c.y - 10f),
                        end = Offset(c.x, c.y + 10f),
                        strokeWidth = 2f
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
                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round, pathEffect = fallbackDash)
                    )
                    if (showEndpoints) {
                        val sRad = Math.toRadians(ent.startAngleDeg.toDouble())
                        val eRad = Math.toRadians(ent.endAngleDeg.toDouble())
                        val sp1 = worldToScreen(Pt2D((ent.center.x + ent.radius * cos(sRad)).toFloat(), (ent.center.y + ent.radius * sin(sRad)).toFloat()))
                        val sp2 = worldToScreen(Pt2D((ent.center.x + ent.radius * cos(eRad)).toFloat(), (ent.center.y + ent.radius * sin(eRad)).toFloat()))
                        drawCircle(color = Color(0xFFF97316), radius = 5.5f, center = sp1)
                        drawCircle(color = Color(0xFFF97316), radius = 5.5f, center = sp2)
                    }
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

            if (shapeDragStart != null && shapeDragCurrent != null) {
                val p1 = shapeDragStart
                val p2 = shapeDragCurrent
                val isLineShape = activeTool == CanvasTool.LINE_TOOL &&
                    (activeLineSubMode == LineToolSubMode.RECTANGLE ||
                        activeLineSubMode == LineToolSubMode.CIRCLE ||
                        activeLineSubMode == LineToolSubMode.POLYGON)
                val isPieceShape = activeTool == CanvasTool.PIECE_TOOL &&
                    (activePieceSubMode == PieceToolSubMode.PIECE_RECTANGLE ||
                        activePieceSubMode == PieceToolSubMode.PIECE_CIRCLE ||
                        activePieceSubMode == PieceToolSubMode.PIECE_POLYGON)

                if (isLineShape || isPieceShape) {
                    val previewStyle = if (isPieceShape) PolylineLineStyle.SOLID else PolylineLineStyle.DASHED
                    val isRect = (isLineShape && activeLineSubMode == LineToolSubMode.RECTANGLE) ||
                        (isPieceShape && activePieceSubMode == PieceToolSubMode.PIECE_RECTANGLE)
                    val isCirc = (isLineShape && activeLineSubMode == LineToolSubMode.CIRCLE) ||
                        (isPieceShape && activePieceSubMode == PieceToolSubMode.PIECE_CIRCLE)
                    val isPoly = (isLineShape && activeLineSubMode == LineToolSubMode.POLYGON) ||
                        (isPieceShape && activePieceSubMode == PieceToolSubMode.PIECE_POLYGON)

                    when {
                        isRect -> {
                            val rectPts = buildRectanglePoints(p1, p2).map(::worldToScreen)
                            drawStyledEntityPath(
                                screenPts = rectPts,
                                closed = true,
                                style = previewStyle,
                                strokeColor = activeDrawColor,
                                strokeWidth = activeLineThickness.pxWidth,
                                dashedEffect = dashedEffect
                            )
                            val w = abs(p2.x - p1.x)
                            val h = abs(p2.y - p1.y)
                            val midScr = worldToScreen(Pt2D((p1.x + p2.x) * 0.5f, (p1.y + p2.y) * 0.5f))
                            nativeCanvas.drawText(
                                String.format(Locale.US, "%.1f × %.1f %s", w, h, unitLabel),
                                midScr.x,
                                midScr.y,
                                measureLabelPaint
                            )
                        }
                        isCirc -> {
                            val r = hypot(p2.x - p1.x, p2.y - p1.y)
                            val cScr = worldToScreen(p1)
                            val rPx = max(r * scale, 2f)
                            drawCircle(
                                color = activeDrawColor,
                                radius = rPx,
                                center = cScr,
                                style = Stroke(
                                    width = activeLineThickness.pxWidth,
                                    pathEffect = if (isPieceShape) null else dashedEffect
                                )
                            )
                            drawCircle(color = activeDrawColor, radius = 5f, center = cScr)
                            nativeCanvas.drawText(
                                String.format(Locale.US, "R=%.1f %s", r, unitLabel),
                                cScr.x + 12f,
                                cScr.y - 12f,
                                measureLabelPaint
                            )
                        }
                        isPoly -> {
                            val r = hypot(p2.x - p1.x, p2.y - p1.y)
                            val ang = atan2((p2.y - p1.y).toDouble(), (p2.x - p1.x).toDouble())
                            val polyPts = buildRegularPolygonPoints(p1, r, 6, ang).map(::worldToScreen)
                            drawStyledEntityPath(
                                screenPts = polyPts,
                                closed = true,
                                style = previewStyle,
                                strokeColor = activeDrawColor,
                                strokeWidth = activeLineThickness.pxWidth,
                                dashedEffect = dashedEffect
                            )
                            val cScr = worldToScreen(p1)
                            drawCircle(color = activeDrawColor, radius = 5f, center = cScr)
                            nativeCanvas.drawText(
                                String.format(Locale.US, "R=%.1f %s", r, unitLabel),
                                cScr.x + 12f,
                                cScr.y - 12f,
                                measureLabelPaint
                            )
                        }
                    }
                }
            }

            if (activeTool == CanvasTool.PIECE_TOOL && (selectedId >= 0 || lockedPieceGroupIds.isNotEmpty())) {
                val effectiveGroup = if (lockedPieceGroupIds.isNotEmpty()) lockedPieceGroupIds else setOf(selectedId)
                val pivotWorld = transformPivot ?: computeGroupAnchor(currentModel.entities, effectiveGroup)
                val ps = worldToScreen(pivotWorld)
                drawCircle(
                    color = Color(0xFFFB923C),
                    radius = 28f,
                    center = ps,
                    style = Stroke(width = 3f, pathEffect = shadowEffect)
                )
                drawCircle(
                    color = Color(0xFFFB923C),
                    radius = 10f,
                    center = ps
                )
                drawLine(
                    color = Color(0xFFFB923C),
                    start = Offset(ps.x - 18f, ps.y),
                    end = Offset(ps.x + 18f, ps.y),
                    strokeWidth = 2.5f
                )
                drawLine(
                    color = Color(0xFFFB923C),
                    start = Offset(ps.x, ps.y - 18f),
                    end = Offset(ps.x, ps.y + 18f),
                    strokeWidth = 2.5f
                )
            }

            if (activeTool == CanvasTool.PIECE_TOOL && alignPts.isNotEmpty()) {
                alignPts.forEachIndexed { idx, apt ->
                    val sp = worldToScreen(apt)
                    val ptColor = if (idx < 2) Color(0xFFF472B6) else Color(0xFF34D399)
                    drawCircle(color = ptColor, radius = 12f, center = sp)
                    drawCircle(color = Color.White, radius = 12f, center = sp, style = Stroke(width = 2.5f))
                    nativeCanvas.drawText("P${idx + 1}", sp.x + 14f, sp.y - 10f, measureLabelPaint)
                }
            }

            if (showMeasuredLabels) {
                measuredAreas.forEach { areaRef ->
                    if (areaRef.polygonPoints.size >= 3) {
                        val polyPath = Path()
                        val firstScr = worldToScreen(areaRef.polygonPoints.first())
                        polyPath.moveTo(firstScr.x, firstScr.y)
                        for (i in 1 until areaRef.polygonPoints.size) {
                            val sp = worldToScreen(areaRef.polygonPoints[i])
                            polyPath.lineTo(sp.x, sp.y)
                        }
                        polyPath.close()
                        drawPath(
                            path = polyPath,
                            color = Color(0x3338BDF8)
                        )
                        drawPath(
                            path = polyPath,
                            color = Color(0xFF38BDF8),
                            style = Stroke(width = 4f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )
                        val centerScr = worldToScreen(polygonCentroid(areaRef.polygonPoints))
                        nativeCanvas.drawText(
                            areaRef.label,
                            centerScr.x - 36f,
                            centerScr.y,
                            areaLabelPaint
                        )
                    }
                }

                measuredSegments.forEach { seg ->
                    if (seg.pathPoints.size >= 2) {
                        val path = Path()
                        val firstScr = worldToScreen(seg.pathPoints.first())
                        path.moveTo(firstScr.x, firstScr.y)
                        for (i in 1 until seg.pathPoints.size) {
                            val sp = worldToScreen(seg.pathPoints[i])
                            path.lineTo(sp.x, sp.y)
                        }
                        drawPath(
                            path = path,
                            color = Color(0xFF34D399),
                            style = Stroke(width = 5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )
                        val midIdx = seg.pathPoints.size / 2
                        val labelAnchor = worldToScreen(seg.pathPoints[midIdx])
                        nativeCanvas.drawText(
                            String.format(Locale.US, "%s%.2f %s", seg.labelPrefix, seg.length, unitLabel),
                            labelAnchor.x + 12f,
                            labelAnchor.y - 12f,
                            measureLabelPaint
                        )
                    }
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
                        val midX = (p1.x + p2.x) * 0.5f + 12f
                        val midY = (p1.y + p2.y) * 0.5f - 12f
                        nativeCanvas.drawText(
                            String.format(Locale.US, "%.2f %s", dist, unitLabel),
                            midX,
                            midY,
                            measureLabelPaint
                        )
                    }
                }
            }

            if (divideTwoPtStart != null) {
                val sp = worldToScreen(divideTwoPtStart)
                drawCircle(color = Color(0xFFFB923C), radius = 10f, center = sp)
                drawCircle(color = Color.White, radius = 10f, center = sp, style = Stroke(width = 2.5f))
            }

            dividedMarkers.forEach { dm ->
                val resolvedPathAndLen: Pair<List<Pt2D>, Float>? = if (dm.targetEntityId != null) {
                    val liveEnt = currentModel.entities.firstOrNull { it.id == dm.targetEntityId }
                    liveEnt?.let(::getEntityPolylinePathAndLength)
                } else if (dm.p1 != null && dm.p2 != null) {
                    val d = hypot(dm.p2.x - dm.p1.x, dm.p2.y - dm.p1.y)
                    listOf(dm.p1, dm.p2) to d
                } else {
                    null
                }

                if (resolvedPathAndLen != null) {
                    val (pathPts, totalLen) = resolvedPathAndLen
                    if (dm.p1 != null && dm.p2 != null) {
                        val s1 = worldToScreen(dm.p1)
                        val s2 = worldToScreen(dm.p2)
                        drawLine(
                            color = Color(0xFFFB923C),
                            start = s1,
                            end = s2,
                            strokeWidth = 3.5f,
                            pathEffect = dashedEffect
                        )
                        drawCircle(color = Color(0xFFFB923C), radius = 8f, center = s1)
                        drawCircle(color = Color(0xFFFB923C), radius = 8f, center = s2)
                    }
                    val divPts = computeDividedPointsOnPath(pathPts, closed = false, divisions = dm.divisions)
                    val segMidPts = computeDividedSegmentMidpoints(pathPts, divisions = dm.divisions)
                    val eachLen = totalLen / dm.divisions.toFloat()

                    divPts.forEach { dpt ->
                        val sp = worldToScreen(dpt)
                        drawCircle(color = Color(0xFFFB923C), radius = 10f, center = sp)
                        drawCircle(color = Color.White, radius = 10f, center = sp, style = Stroke(width = 2.5f))
                    }
                    segMidPts.forEach { mpt ->
                        val sp = worldToScreen(mpt)
                        nativeCanvas.drawText(
                            String.format(Locale.US, "%.2f %s", eachLen, unitLabel),
                            sp.x + 8f,
                            sp.y - 8f,
                            divideOrangePaint
                        )
                    }
                }
            }

            if (drawPoints.isNotEmpty()) {
                if (activeTool == CanvasTool.LINE_TOOL && activeLineSubMode == LineToolSubMode.POLYLINE && drawPoints.size >= 2) {
                    drawStyledEntityPath(
                        screenPts = drawPoints.map(::worldToScreen),
                        closed = false,
                        style = PolylineLineStyle.DASHED,
                        strokeColor = activeDrawColor,
                        strokeWidth = activeLineThickness.pxWidth,
                        dashedEffect = dashedEffect
                    )
                }
                for (pt in drawPoints) {
                    drawCircle(color = activeDrawColor, radius = 8f, center = worldToScreen(pt))
                }
            }

            if (snappedPoint != null) {
                val sp = worldToScreen(snappedPoint)
                drawCircle(
                    color = Color(0xFF22D3EE),
                    radius = 16f,
                    center = sp,
                    style = Stroke(width = 3f)
                )
                drawCircle(
                    color = Color(0xFF22D3EE),
                    radius = 5f,
                    center = sp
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
            .width(58.dp)
            .height(34.dp)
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
                    var selectedOuterPieceIds by remember { mutableStateOf<Set<Int>>(emptySet()) }
                    var lockedPieceGroupIds by remember { mutableStateOf<Set<Int>>(emptySet()) }
                    var activePieceSubMode by remember { mutableStateOf(PieceToolSubMode.SELECT_PIECE) }
                    var allInitialEntities by remember { mutableStateOf<Map<Int, DxfEntity>>(emptyMap()) }
                    var fitCounter by remember { mutableIntStateOf(0) }
                    var statusText by remember { mutableStateOf("请选择 DXF 或 Gerber ZIP 文件") }
                    var currentUnit by remember { mutableStateOf(LengthUnit.MM) }
                    var pendingOpenUnit by remember { mutableStateOf(LengthUnit.MM) }
                    var detectedUnitNote by remember { mutableStateOf("") }
                    var showUnitPickerDialog by remember { mutableStateOf(false) }
                    var pendingUri by remember { mutableStateOf<Uri?>(null) }
                    var saveAsMenuExpanded by remember { mutableStateOf(false) }

                    var showControlCountDialog by remember { mutableStateOf(false) }
                    var controlCountInput by remember { mutableStateOf("") }
                    var pointToolSubMode by remember { mutableStateOf(PointToolSubMode.NONE) }
                    var selectedPointIndices by remember { mutableStateOf<Set<Int>>(emptySet()) }

                    var showPieceMoveDialog by remember { mutableStateOf(false) }
                    var pieceMoveXInput by remember { mutableStateOf("") }
                    var pieceMoveYInput by remember { mutableStateOf("") }
                    var pieceMoveDistInput by remember { mutableStateOf("") }
                    var pieceMoveDir by remember { mutableStateOf(MoveDirection4.RIGHT) }

                    var showPieceRotateDialog by remember { mutableStateOf(false) }
                    var showPieceFlipDialog by remember { mutableStateOf(false) }

                    var seamAllowanceMm by remember { mutableFloatStateOf(10f) }
                    var showSeamWidthDialog by remember { mutableStateOf(false) }
                    var seamWidthInput by remember { mutableStateOf("10") }

                    var showPointMoveDialog by remember { mutableStateOf(false) }
                    var pointMoveXInput by remember { mutableStateOf("") }
                    var pointMoveYInput by remember { mutableStateOf("") }
                    var pointMoveDistInput by remember { mutableStateOf("") }
                    var pointMoveDir by remember { mutableStateOf(MoveDirection4.RIGHT) }

                    var activeColorPreset by remember { mutableStateOf(DrawColorPreset.RED) }
                    var activeLineThickness by remember { mutableStateOf(LineThicknessPreset.THIN) }
                    var activePolylineLineStyle by remember { mutableStateOf(PolylineLineStyle.DASHED) }
                    var showColorPaletteDialog by remember { mutableStateOf(false) }

                    var activeTool by remember { mutableStateOf(CanvasTool.PIECE_TOOL) }
                    var activeLineSubMode by remember { mutableStateOf(LineToolSubMode.SELECT_LINE) }
                    var shapeDragStart by remember { mutableStateOf<Pt2D?>(null) }
                    var shapeDragCurrent by remember { mutableStateOf<Pt2D?>(null) }
                    var showShapeSizeDialog by remember { mutableStateOf(false) }
                    var pendingShapeAnchor by remember { mutableStateOf<Pt2D?>(null) }
                    var pendingShapeDirEnd by remember { mutableStateOf<Pt2D?>(null) }
                    var shapeWidthInput by remember { mutableStateOf("") }
                    var shapeHeightInput by remember { mutableStateOf("") }
                    var shapeRadiusInput by remember { mutableStateOf("") }
                    var shapeSidesInput by remember { mutableStateOf("6") }

                    var showDrawDimensionDialog by remember { mutableStateOf(false) }
                    var drawLengthInput by remember { mutableStateOf("") }
                    var drawDxInput by remember { mutableStateOf("") }
                    var drawDyInput by remember { mutableStateOf("") }

                    var divideSubMode by remember { mutableStateOf(DivideSubMode.TWO_POINTS) }
                    var divideTwoPtStart by remember { mutableStateOf<Pt2D?>(null) }
                    var pendingDivideTwoPtEnd by remember { mutableStateOf<Pt2D?>(null) }
                    var showDivideDialog by remember { mutableStateOf(false) }
                    var divideCountInput by remember { mutableStateOf("2") }
                    var pendingDivideSegment by remember { mutableStateOf<MeasuredSegmentRef?>(null) }
                    var dividedMarkers by remember { mutableStateOf<List<DividedLineMarker>>(emptyList()) }
                    var nextDivideId by remember { mutableIntStateOf(1) }

                    var showTexts by remember { mutableStateOf(false) }
                    var showPieceColorFill by remember { mutableStateOf(false) }
                    var showEndpoints by remember { mutableStateOf(true) }
                    var measureSubMode by remember { mutableStateOf(MeasureSubMode.TWO_POINTS) }
                    var measureStart by remember { mutableStateOf<Pt2D?>(null) }
                    var measureEnd by remember { mutableStateOf<Pt2D?>(null) }
                    var measuredSegments by remember { mutableStateOf<List<MeasuredSegmentRef>>(emptyList()) }
                    var measuredAreas by remember { mutableStateOf<List<MeasuredAreaRef>>(emptyList()) }
                    var showMeasuredLabels by remember { mutableStateOf(true) }
                    var drawPoints by remember { mutableStateOf<List<Pt2D>>(emptyList()) }
                    var snappedPoint by remember { mutableStateOf<Pt2D?>(null) }
                    var selectedControlIdx by remember { mutableStateOf<Int?>(null) }
                    var transformPivot by remember { mutableStateOf<Pt2D?>(null) }
                    var pieceDragRecorded by remember { mutableStateOf(false) }
                    var alignPickMode by remember { mutableStateOf(false) }
                    var alignPts by remember { mutableStateOf<List<Pt2D>>(emptyList()) }

                    var shadowToggleEnabled by remember { mutableStateOf(true) }

                    fun commitModelChange(nextModel: DxfModel) {
                        val current = model ?: return
                        undoStack = undoStack + current
                        redoStack = emptyList()
                        model = nextModel
                    }

                    fun ensureShadowSnapshotForGroup(current: DxfModel, targetGroupIds: Set<Int>): DxfModel {
                        shadowToggleEnabled = true
                        var changed = false
                        val updated = current.entities.map { ent ->
                            if (ent.id in targetGroupIds && ent is DxfEntity.PolylineEntity) {
                                val initEnt = allInitialEntities[ent.id] as? DxfEntity.PolylineEntity
                                val baseShadowPts = initEnt?.points?.takeIf { it.isNotEmpty() }
                                    ?: if (ent.shadowPoints.isEmpty()) ent.points.toList() else ent.shadowPoints
                                val baseShadowCtrl = initEnt?.controlPoints?.takeIf { it.isNotEmpty() }
                                    ?: if (ent.shadowControlPoints.isEmpty()) ent.controlPoints.toList() else ent.shadowControlPoints
                                if (!ent.showShadow || ent.shadowPoints.isEmpty()) {
                                    changed = true
                                    ent.copy(
                                        shadowPoints = baseShadowPts,
                                        shadowControlPoints = baseShadowCtrl,
                                        showShadow = true
                                    )
                                } else {
                                    ent
                                }
                            } else {
                                ent
                            }
                        }
                        return if (changed) current.copy(entities = updated) else current
                    }

                    fun rebuildPieceSelectionFromOuterIds(current: DxfModel, outerIds: Set<Int>) {
                        val validOuterIds = outerIds.filter { oid ->
                            current.entities.any { it.id == oid }
                        }.toSet()
                        selectedOuterPieceIds = validOuterIds
                        if (validOuterIds.isEmpty()) {
                            selectedId = -1
                            lockedPieceGroupIds = emptySet()
                            transformPivot = null
                            statusText = "点选裁片：第一次点选择，第二次点取消选择，可多选"
                        } else {
                            val combined = LinkedHashSet<Int>()
                            validOuterIds.forEach { oid ->
                                val anchor = current.entities.firstOrNull { it.id == oid }
                                if (anchor != null) {
                                    combined.addAll(collectPieceGroupIds(current.entities, anchor))
                                }
                            }
                            selectedId = validOuterIds.first()
                            lockedPieceGroupIds = combined
                            transformPivot = computeGroupAnchor(current.entities, combined)
                            statusText = "已选 ${validOuterIds.size} 个裁片（${combined.size} 项），单指拖移或双指输数值"
                        }
                    }

                    fun selectPieceAtTap(tapWorld: Pt2D) {
                        val current = model ?: return
                        val hitPiece = findContainingPieceAtPoint(tapWorld, current.entities, 3.0f)
                        if (hitPiece != null) {
                            val nextOuter = if (hitPiece.id in selectedOuterPieceIds) {
                                selectedOuterPieceIds - hitPiece.id
                            } else {
                                selectedOuterPieceIds + hitPiece.id
                            }
                            rebuildPieceSelectionFromOuterIds(current, nextOuter)
                        } else {
                            statusText = "请点选裁片内部（已选 ${selectedOuterPieceIds.size} 个）"
                        }
                    }

                    fun selectPiecePivotAtTap(tapWorld: Pt2D, snapRadiusWorld: Float) {
                        val current = model ?: return
                        val (snapped, hitSnap) = snapOntoEndpointsOnly(tapWorld, current.entities, snapRadiusWorld)
                        transformPivot = if (hitSnap) snapped else tapWorld
                        statusText = if (hitSnap) "旋转中心已吸附端点，双指点按选角度" else "已设旋转中心，双指点按选角度"
                    }

                    fun applySeamAllowanceToPiece(piece: DxfEntity.PolylineEntity, seamWidthCurrentUnit: Float) {
                        val current = model ?: return
                        if (piece.points.size < 3) return
                        val defaultZipEntry = zipSession?.entries?.firstOrNull { it.parsedAsText }?.name
                        val seamPts = offsetClosedPolygonOutward(piece.points, seamWidthCurrentUnit)
                        val existingSeam = current.entities.firstOrNull {
                            it is DxfEntity.PolylineEntity &&
                                it.ownerPieceId == piece.id &&
                                (it.layer.contains("SEAM", ignoreCase = true) || it.layer.contains("缝份"))
                        } as? DxfEntity.PolylineEntity

                        val updatedEntities = if (existingSeam != null) {
                            current.entities.map { ent ->
                                if (ent.id == existingSeam.id) {
                                    existingSeam.copy(
                                        points = seamPts,
                                        controlPoints = seamPts,
                                        arcControlFlags = List(seamPts.size) { false }
                                    )
                                } else {
                                    ent
                                }
                            }
                        } else {
                            val seamEnt = DxfEntity.PolylineEntity(
                                id = nextEntityId++,
                                layer = "PIECE_SEAM_DASH",
                                points = seamPts,
                                closed = true,
                                isInternal = true,
                                colorArgb = piece.colorArgb ?: DrawColorPreset.CYAN.color.toArgb(),
                                dxfColorIndex = piece.dxfColorIndex ?: DrawColorPreset.CYAN.dxfColorIndex,
                                controlPoints = seamPts,
                                arcControlFlags = List(seamPts.size) { false },
                                sourceZipEntry = defaultZipEntry,
                                lineStyle = PolylineLineStyle.DASHED,
                                strokeWidthPx = activeLineThickness.pxWidth,
                                ownerPieceId = piece.id
                            )
                            current.entities + seamEnt
                        }

                        val b = computeBounds(updatedEntities)
                        val nextModel = current.copy(
                            entities = updatedEntities,
                            minX = b[0],
                            minY = b[1],
                            maxX = b[2],
                            maxY = b[3]
                        )
                        commitModelChange(nextModel)
                        rebuildPieceSelectionFromOuterIds(nextModel, selectedOuterPieceIds + piece.id)
                        statusText = String.format(Locale.US, "已加外缝份 %.2f %s", seamWidthCurrentUnit, currentUnit.label)
                    }

                    fun handleSeamAllowanceTap(tapWorld: Pt2D, hitToleranceWorld: Float) {
                        val current = model ?: return
                        val solidPolys = current.entities.filterIsInstance<DxfEntity.PolylineEntity>()
                            .filter { it.points.size >= 3 && isOuterSolidEntity(it) }
                        var hitPiece: DxfEntity.PolylineEntity? = null
                        var bestDist = hitToleranceWorld
                        for (poly in solidPolys) {
                            var dMin = Float.POSITIVE_INFINITY
                            for (i in 0 until poly.points.size - 1) {
                                dMin = min(dMin, distToSegment(tapWorld, poly.points[i], poly.points[i + 1]))
                            }
                            dMin = min(dMin, distToSegment(tapWorld, poly.points.last(), poly.points.first()))
                            if (dMin < bestDist) {
                                bestDist = dMin
                                hitPiece = poly
                            }
                        }
                        if (hitPiece == null) {
                            hitPiece = findContainingPieceAtPoint(tapWorld, current.entities, hitToleranceWorld)
                        }
                        if (hitPiece != null) {
                            val widthInUnit = seamAllowanceMm / currentUnit.mmFactor
                            applySeamAllowanceToPiece(hitPiece, widthInUnit)
                        } else {
                            statusText = "请点选裁片实线轮廓添加缝份"
                        }
                    }

                    fun deleteSelectedPieces() {
                        val current = model ?: return
                        val toDelete = if (lockedPieceGroupIds.isNotEmpty()) {
                            lockedPieceGroupIds
                        } else if (selectedId >= 0) {
                            setOf(selectedId)
                        } else {
                            emptySet()
                        }
                        if (toDelete.isEmpty()) return
                        val updatedEntities = current.entities.filterNot { it.id in toDelete }
                        commitModelChange(current.copy(entities = updatedEntities))
                        dividedMarkers = dividedMarkers.filterNot { it.targetEntityId in toDelete }
                        selectedId = -1
                        selectedOuterPieceIds = emptySet()
                        lockedPieceGroupIds = emptySet()
                        transformPivot = null
                        alignPickMode = false
                        alignPts = emptyList()
                        statusText = "已删除选定裁片（共 ${toDelete.size} 项）"
                    }

                    fun finishCurrentDrawing() {
                        val current = model ?: return
                        val defaultZipEntry = zipSession?.entries?.firstOrNull { it.parsedAsText }?.name
                        if (activeTool == CanvasTool.LINE_TOOL && activeLineSubMode == LineToolSubMode.POLYLINE && drawPoints.size >= 2) {
                            val assignedPieceId = findContainingPieceIdForPoints(drawPoints, current.entities)
                            val newPoly = DxfEntity.PolylineEntity(
                                id = nextEntityId++,
                                layer = buildStyleLayerName("CUSTOM_LINE", PolylineLineStyle.DASHED),
                                points = drawPoints,
                                closed = false,
                                isInternal = true,
                                colorArgb = activeColorPreset.color.toArgb(),
                                dxfColorIndex = activeColorPreset.dxfColorIndex,
                                controlPoints = drawPoints,
                                arcControlFlags = List(drawPoints.size) { false },
                                isSmoothArc = false,
                                sourceZipEntry = defaultZipEntry,
                                lineStyle = PolylineLineStyle.DASHED,
                                strokeWidthPx = activeLineThickness.pxWidth,
                                ownerPieceId = assignedPieceId
                            )
                            commitModelChange(current.copy(entities = current.entities + newPoly))
                            selectedId = newPoly.id
                            activeLineSubMode = LineToolSubMode.SELECT_LINE
                            statusText = "已添加虚线(${drawPoints.size}点)，已切回选择线"
                        }
                        drawPoints = emptyList()
                        snappedPoint = null
                    }

                    fun commitCreatedPieceShape(
                        pieceSubMode: PieceToolSubMode,
                        anchor: Pt2D,
                        dirEnd: Pt2D,
                        rectLen: Float? = null,
                        rectWid: Float? = null,
                        circleRadius: Float? = null,
                        polySides: Int = 6
                    ) {
                        val current = model ?: DxfModel(emptyList(), 0f, 0f, 100f, 100f)
                        val defaultZipEntry = zipSession?.entries?.firstOrNull { it.parsedAsText }?.name
                        val colorArgb = activeColorPreset.color.toArgb()
                        val dxfIdx = activeColorPreset.dxfColorIndex
                        val strokeW = activeLineThickness.pxWidth

                        val outerPts: List<Pt2D> = when (pieceSubMode) {
                            PieceToolSubMode.PIECE_RECTANGLE -> {
                                val signX = if (dirEnd.x >= anchor.x) 1f else -1f
                                val signY = if (dirEnd.y >= anchor.y) 1f else -1f
                                val len = rectLen?.let { abs(it) } ?: abs(dirEnd.x - anchor.x)
                                val wid = rectWid?.let { abs(it) } ?: abs(dirEnd.y - anchor.y)
                                val p2 = Pt2D(anchor.x + signX * max(len, 2f), anchor.y + signY * max(wid, 2f))
                                buildRectanglePoints(anchor, p2)
                            }
                            PieceToolSubMode.PIECE_CIRCLE -> {
                                val r = circleRadius?.let { abs(it) } ?: hypot(dirEnd.x - anchor.x, dirEnd.y - anchor.y)
                                buildRegularPolygonPoints(anchor, max(r, 2f), 48, 0.0)
                            }
                            PieceToolSubMode.PIECE_POLYGON -> {
                                val r = circleRadius?.let { abs(it) } ?: hypot(dirEnd.x - anchor.x, dirEnd.y - anchor.y)
                                val sides = polySides.coerceIn(3, 64)
                                val startAng = if (hypot(dirEnd.x - anchor.x, dirEnd.y - anchor.y) > 1e-3f) {
                                    atan2((dirEnd.y - anchor.y).toDouble(), (dirEnd.x - anchor.x).toDouble())
                                } else {
                                    -PI / 2.0
                                }
                                buildRegularPolygonPoints(anchor, max(r, 2f), sides, startAng)
                            }
                            else -> return
                        }

                        if (doesPolygonOverlapExistingPieces(outerPts, current.entities)) {
                            statusText = "新建裁片只能在空白区域操作"
                            return
                        }

                        val seamOffsetUnit = seamAllowanceMm / currentUnit.mmFactor
                        val seamPts = offsetClosedPolygonOutward(outerPts, seamOffsetUnit)
                        val pb = computeBounds(
                            listOf(
                                DxfEntity.PolylineEntity(
                                    id = 0,
                                    layer = "TMP",
                                    points = outerPts,
                                    closed = true
                                )
                            )
                        )
                        val midY = (pb[1] + pb[3]) * 0.5f
                        val spanX = max(pb[2] - pb[0], 1f)
                        val grainMargin = spanX * 0.18f
                        val grainStart = Pt2D(pb[0] + grainMargin, midY)
                        val grainEnd = Pt2D(pb[2] - grainMargin, midY)

                        val pieceId = nextEntityId++
                        val outerPieceEnt = DxfEntity.PolylineEntity(
                            id = pieceId,
                            layer = "NEW_PIECE_SOLID",
                            points = outerPts,
                            closed = true,
                            isInternal = false,
                            colorArgb = colorArgb,
                            dxfColorIndex = dxfIdx,
                            controlPoints = outerPts,
                            arcControlFlags = List(outerPts.size) { false },
                            sourceZipEntry = defaultZipEntry,
                            lineStyle = PolylineLineStyle.SOLID,
                            strokeWidthPx = strokeW,
                            ownerPieceId = pieceId
                        )
                        val seamEnt = DxfEntity.PolylineEntity(
                            id = nextEntityId++,
                            layer = "NEW_PIECE_SEAM_DASH",
                            points = seamPts,
                            closed = true,
                            isInternal = true,
                            colorArgb = colorArgb,
                            dxfColorIndex = dxfIdx,
                            controlPoints = seamPts,
                            arcControlFlags = List(seamPts.size) { false },
                            sourceZipEntry = defaultZipEntry,
                            lineStyle = PolylineLineStyle.DASHED,
                            strokeWidthPx = strokeW,
                            ownerPieceId = pieceId
                        )
                        val grainEnt = DxfEntity.LineEntity(
                            id = nextEntityId++,
                            layer = "GRAINLINE_ARROW",
                            start = grainStart,
                            end = grainEnd,
                            isInternal = true,
                            colorArgb = DrawColorPreset.ORANGE.color.toArgb(),
                            dxfColorIndex = DrawColorPreset.ORANGE.dxfColorIndex,
                            sourceZipEntry = defaultZipEntry,
                            lineStyle = PolylineLineStyle.ARROW,
                            strokeWidthPx = strokeW,
                            ownerPieceId = pieceId
                        )

                        val updatedEntities = current.entities + listOf(outerPieceEnt, seamEnt, grainEnt)
                        val b = computeBounds(updatedEntities)
                        val nextModel = current.copy(
                            entities = updatedEntities,
                            minX = b[0],
                            minY = b[1],
                            maxX = b[2],
                            maxY = b[3]
                        )
                        if (model != null) {
                            commitModelChange(nextModel)
                        } else {
                            model = nextModel
                        }
                        allInitialEntities = allInitialEntities + mapOf(
                            outerPieceEnt.id to outerPieceEnt,
                            seamEnt.id to seamEnt,
                            grainEnt.id to grainEnt
                        )
                        activePieceSubMode = PieceToolSubMode.SELECT_PIECE
                        rebuildPieceSelectionFromOuterIds(nextModel, setOf(pieceId))
                        statusText = String.format(
                            Locale.US,
                            "已生成${pieceSubMode.label}裁片(含水平布纹线及 %.1f%s 外缝份)",
                            seamOffsetUnit,
                            currentUnit.label
                        )
                    }

                    fun commitCreatedShape(
                        lineSubMode: LineToolSubMode,
                        anchor: Pt2D,
                        dirEnd: Pt2D,
                        rectLen: Float? = null,
                        rectWid: Float? = null,
                        circleRadius: Float? = null,
                        polySides: Int = 6
                    ) {
                        val current = model ?: return
                        val containingPiece = findContainingPieceAtPoint(anchor, current.entities, 2.5f)
                        if (containingPiece == null) {
                            statusText = "起点必须在裁片内部"
                            return
                        }
                        val defaultZipEntry = zipSession?.entries?.firstOrNull { it.parsedAsText }?.name
                        val colorArgb = activeColorPreset.color.toArgb()
                        val dxfIdx = activeColorPreset.dxfColorIndex
                        val strokeW = activeLineThickness.pxWidth

                        when (lineSubMode) {
                            LineToolSubMode.RECTANGLE -> {
                                val signX = if (dirEnd.x >= anchor.x) 1f else -1f
                                val signY = if (dirEnd.y >= anchor.y) 1f else -1f
                                val len = rectLen?.let { abs(it) } ?: abs(dirEnd.x - anchor.x)
                                val wid = rectWid?.let { abs(it) } ?: abs(dirEnd.y - anchor.y)
                                val p2 = Pt2D(anchor.x + signX * max(len, 0.5f), anchor.y + signY * max(wid, 0.5f))
                                val pts = buildRectanglePoints(anchor, p2)
                                val rectPoly = DxfEntity.PolylineEntity(
                                    id = nextEntityId++,
                                    layer = "CUSTOM_SHAPE_RECT_DASH",
                                    points = pts,
                                    closed = true,
                                    isInternal = true,
                                    colorArgb = colorArgb,
                                    dxfColorIndex = dxfIdx,
                                    controlPoints = pts,
                                    arcControlFlags = List(pts.size) { false },
                                    sourceZipEntry = defaultZipEntry,
                                    lineStyle = PolylineLineStyle.DASHED,
                                    strokeWidthPx = strokeW,
                                    ownerPieceId = containingPiece.id
                                )
                                commitModelChange(current.copy(entities = current.entities + rectPoly))
                                selectedId = rectPoly.id
                                activeLineSubMode = LineToolSubMode.SELECT_LINE
                                statusText = String.format(Locale.US, "已创建矩形虚线 %.1f×%.1f %s", max(len, 0.5f), max(wid, 0.5f), currentUnit.label)
                            }
                            LineToolSubMode.CIRCLE -> {
                                val r = circleRadius?.let { abs(it) } ?: hypot(dirEnd.x - anchor.x, dirEnd.y - anchor.y)
                                val finalR = max(r, 0.5f)
                                val circleEnt = DxfEntity.CircleEntity(
                                    id = nextEntityId++,
                                    layer = "CUSTOM_SHAPE_CIRCLE_DASH",
                                    center = anchor,
                                    radius = finalR,
                                    isInternal = true,
                                    colorArgb = colorArgb,
                                    dxfColorIndex = dxfIdx,
                                    sourceZipEntry = defaultZipEntry,
                                    lineStyle = PolylineLineStyle.DASHED,
                                    strokeWidthPx = strokeW,
                                    ownerPieceId = containingPiece.id
                                )
                                commitModelChange(current.copy(entities = current.entities + circleEnt))
                                selectedId = circleEnt.id
                                activeLineSubMode = LineToolSubMode.SELECT_LINE
                                statusText = String.format(Locale.US, "已创建圆形虚线 R=%.1f %s", finalR, currentUnit.label)
                            }
                            LineToolSubMode.POLYGON -> {
                                val r = circleRadius?.let { abs(it) } ?: hypot(dirEnd.x - anchor.x, dirEnd.y - anchor.y)
                                val finalR = max(r, 0.5f)
                                val sides = polySides.coerceIn(3, 64)
                                val startAng = if (hypot(dirEnd.x - anchor.x, dirEnd.y - anchor.y) > 1e-3f) {
                                    atan2((dirEnd.y - anchor.y).toDouble(), (dirEnd.x - anchor.x).toDouble())
                                } else {
                                    -PI / 2.0
                                }
                                val pts = buildRegularPolygonPoints(anchor, finalR, sides, startAng)
                                val polyEnt = DxfEntity.PolylineEntity(
                                    id = nextEntityId++,
                                    layer = "CUSTOM_SHAPE_POLY_DASH",
                                    points = pts,
                                    closed = true,
                                    isInternal = true,
                                    colorArgb = colorArgb,
                                    dxfColorIndex = dxfIdx,
                                    controlPoints = pts,
                                    arcControlFlags = List(pts.size) { false },
                                    centerPoint = anchor,
                                    sourceZipEntry = defaultZipEntry,
                                    lineStyle = PolylineLineStyle.DASHED,
                                    strokeWidthPx = strokeW,
                                    ownerPieceId = containingPiece.id
                                )
                                commitModelChange(current.copy(entities = current.entities + polyEnt))
                                selectedId = polyEnt.id
                                activeLineSubMode = LineToolSubMode.SELECT_LINE
                                statusText = String.format(Locale.US, "已创建 %d 边形虚线 R=%.1f %s", sides, finalR, currentUnit.label)
                            }
                            else -> Unit
                        }
                    }

                    fun applyLineStyleToSelectedEntity(style: PolylineLineStyle) {
                        activePolylineLineStyle = style
                        val current = model ?: return
                        val target = current.entities.firstOrNull { it.id == selectedId } ?: return
                        val isDashInternal = style == PolylineLineStyle.DASHED
                        val updatedEntities = current.entities.map { ent ->
                            if (ent.id == target.id) {
                                when (ent) {
                                    is DxfEntity.PolylineEntity -> ent.copy(
                                        layer = updateLayerWithStyle(ent.layer, style),
                                        isInternal = isDashInternal,
                                        lineStyle = style
                                    )
                                    is DxfEntity.LineEntity -> ent.copy(
                                        layer = updateLayerWithStyle(ent.layer, style),
                                        isInternal = isDashInternal,
                                        lineStyle = style
                                    )
                                    is DxfEntity.ArcEntity -> ent.copy(
                                        layer = updateLayerWithStyle(ent.layer, style),
                                        isInternal = isDashInternal,
                                        lineStyle = style
                                    )
                                    is DxfEntity.CircleEntity -> ent.copy(
                                        layer = updateLayerWithStyle(ent.layer, style),
                                        isInternal = isDashInternal,
                                        lineStyle = style
                                    )
                                    else -> ent
                                }
                            } else {
                                ent
                            }
                        }
                        commitModelChange(current.copy(entities = updatedEntities))
                        statusText = "已将当前线改为: ${style.label}"
                    }

                    fun applyLineColorToSelectedEntity(preset: DrawColorPreset) {
                        activeColorPreset = preset
                        val current = model ?: return
                        val target = current.entities.firstOrNull { it.id == selectedId } ?: return
                        val argb = preset.color.toArgb()
                        val updatedEntities = current.entities.map { ent ->
                            if (ent.id == target.id) {
                                when (ent) {
                                    is DxfEntity.PolylineEntity -> ent.copy(colorArgb = argb, dxfColorIndex = preset.dxfColorIndex)
                                    is DxfEntity.LineEntity -> ent.copy(colorArgb = argb, dxfColorIndex = preset.dxfColorIndex)
                                    is DxfEntity.ArcEntity -> ent.copy(colorArgb = argb, dxfColorIndex = preset.dxfColorIndex)
                                    is DxfEntity.CircleEntity -> ent.copy(colorArgb = argb, dxfColorIndex = preset.dxfColorIndex)
                                    is DxfEntity.TextEntity -> ent.copy(colorArgb = argb, dxfColorIndex = preset.dxfColorIndex)
                                }
                            } else {
                                ent
                            }
                        }
                        commitModelChange(current.copy(entities = updatedEntities))
                        statusText = "已将线颜色改为: ${preset.label}"
                    }

                    fun applyLineThicknessToSelectedOrActive(nextThickness: LineThicknessPreset) {
                        activeLineThickness = nextThickness
                        val current = model ?: return
                        val target = current.entities.firstOrNull { it.id == selectedId } ?: return
                        val updatedEntities = current.entities.map { ent ->
                            if (ent.id == target.id) {
                                when (ent) {
                                    is DxfEntity.PolylineEntity -> ent.copy(strokeWidthPx = nextThickness.pxWidth)
                                    is DxfEntity.LineEntity -> ent.copy(strokeWidthPx = nextThickness.pxWidth)
                                    is DxfEntity.ArcEntity -> ent.copy(strokeWidthPx = nextThickness.pxWidth)
                                    is DxfEntity.CircleEntity -> ent.copy(strokeWidthPx = nextThickness.pxWidth)
                                    else -> ent
                                }
                            } else {
                                ent
                            }
                        }
                        commitModelChange(current.copy(entities = updatedEntities))
                        statusText = "线条粗细: ${nextThickness.label}"
                    }

                    fun deleteSelectedEditedLine() {
                        val current = model ?: return
                        if (selectedId < 0) return
                        val updatedEntities = current.entities.filterNot { it.id == selectedId }
                        if (updatedEntities.size == current.entities.size) return
                        commitModelChange(current.copy(entities = updatedEntities))
                        dividedMarkers = dividedMarkers.filterNot { it.targetEntityId == selectedId }
                        selectedId = -1
                        selectedControlIdx = null
                        selectedPointIndices = emptySet()
                        pointToolSubMode = PointToolSubMode.NONE
                        activeLineSubMode = LineToolSubMode.SELECT_LINE
                        statusText = "已删除选中线条"
                    }

                    fun applyDimensionOrXyInDrawing(lenVal: Float?, dxVal: Float?, dyVal: Float?) {
                        val current = model ?: return
                        val updatedPts = applyDimensionOrXyToDrawingPoints(
                            currentPts = drawPoints,
                            anchorPt = snappedPoint,
                            lengthVal = lenVal,
                            dxVal = dxVal,
                            dyVal = dyVal,
                            entities = current.entities
                        )
                        if (updatedPts.isNotEmpty() && findContainingPieceAtPoint(updatedPts.first(), current.entities, 2.5f) == null) {
                            statusText = "起点必须在裁片内部"
                            return
                        }
                        drawPoints = updatedPts
                        statusText = "已按输入数值定位（当前 ${updatedPts.size} 点）"
                    }

                    fun applyOnLineDivision(seg: MeasuredSegmentRef, divisions: Int) {
                        dividedMarkers = dividedMarkers.filterNot { it.targetEntityId == seg.entityId } + DividedLineMarker(
                            id = nextDivideId++,
                            divisions = divisions,
                            targetEntityId = seg.entityId
                        )
                        activeLineSubMode = LineToolSubMode.SELECT_LINE
                        statusText = "已将该线 $divisions 等分，已切回选择线"
                    }

                    fun applyTwoPointDivision(p1: Pt2D, p2: Pt2D, divisions: Int) {
                        dividedMarkers = dividedMarkers + DividedLineMarker(
                            id = nextDivideId++,
                            divisions = divisions,
                            p1 = p1,
                            p2 = p2
                        )
                        activeLineSubMode = LineToolSubMode.SELECT_LINE
                        statusText = "已将两点之间 $divisions 等分，已切回选择线"
                    }

                    fun toggleControlArcAtIndex(targetIdx: Int) {
                        val current = model ?: return
                        val targetPoly = current.entities.firstOrNull {
                            it.id == selectedId && it is DxfEntity.PolylineEntity
                        } as? DxfEntity.PolylineEntity ?: return

                        val baseCtrl = if (targetPoly.controlPoints.isNotEmpty()) {
                            targetPoly.controlPoints.toList()
                        } else {
                            targetPoly.points.toList()
                        }
                        if (targetIdx !in baseCtrl.indices) return

                        val baseFlags = MutableList(baseCtrl.size) { i ->
                            targetPoly.arcControlFlags.getOrElse(i) { false }
                        }
                        val nextFlag = !baseFlags[targetIdx]
                        baseFlags[targetIdx] = nextFlag
                        selectedControlIdx = targetIdx

                        val rebuilt = rebuildEditedPolyline(targetPoly, baseCtrl, baseFlags)
                        val updatedEntities = current.entities.map { if (it.id == targetPoly.id) rebuilt else it }
                        commitModelChange(current.copy(entities = updatedEntities))
                        statusText = if (nextFlag) {
                            "控制点 #${targetIdx + 1} 已转为弧点"
                        } else {
                            "控制点 #${targetIdx + 1} 已转为折点"
                        }
                    }

                    fun handleTapAddControlPoint(tapWorld: Pt2D) {
                        val current = model ?: return
                        val targetPoly = current.entities.firstOrNull {
                            it.id == selectedId && it is DxfEntity.PolylineEntity
                        } as? DxfEntity.PolylineEntity ?: return
                        val (updatedPoly, newIdx) = addControlPointAtTap(targetPoly, tapWorld)
                        selectedControlIdx = newIdx
                        val updatedEntities = current.entities.map { if (it.id == targetPoly.id) updatedPoly else it }
                        commitModelChange(current.copy(entities = updatedEntities))
                        statusText = "已在点选位置增加控制点 #${newIdx + 1}"
                    }

                    fun handleTapRemoveControlPoint(tapWorld: Pt2D, hitRadiusWorld: Float) {
                        val current = model ?: return
                        val targetPoly = current.entities.firstOrNull {
                            it.id == selectedId && it is DxfEntity.PolylineEntity
                        } as? DxfEntity.PolylineEntity ?: return
                        val removedRes = removeControlPointAtTap(targetPoly, tapWorld, hitRadiusWorld)
                        if (removedRes == null) {
                            statusText = "未点中可删除的控制点或已达最少 2 点"
                            return
                        }
                        val (updatedPoly, nextIdx) = removedRes
                        selectedControlIdx = nextIdx
                        selectedPointIndices = emptySet()
                        val updatedEntities = current.entities.map { if (it.id == targetPoly.id) updatedPoly else it }
                        commitModelChange(current.copy(entities = updatedEntities))
                        statusText = "已删除点选控制点（剩余 ${updatedPoly.controlPoints.size} 个）"
                    }

                    fun handleApplyTargetControlCount(targetCount: Int) {
                        val current = model ?: return
                        val targetPoly = current.entities.firstOrNull {
                            it.id == selectedId && it is DxfEntity.PolylineEntity
                        } as? DxfEntity.PolylineEntity ?: return
                        val simplified = simplifyControlPointsPreservingShape(targetPoly, targetCount)
                        selectedControlIdx = 0
                        selectedPointIndices = emptySet()
                        val updatedEntities = current.entities.map { if (it.id == targetPoly.id) simplified else it }
                        commitModelChange(current.copy(entities = updatedEntities))
                        statusText = "已将控制点重分布为 ${simplified.controlPoints.size} 个"
                    }

                    fun applyMoveSelectedPointsByDelta(dx: Float, dy: Float) {
                        val current = model ?: return
                        if (selectedPointIndices.isEmpty()) return
                        val targetPoly = current.entities.firstOrNull {
                            it.id == selectedId && it is DxfEntity.PolylineEntity
                        } as? DxfEntity.PolylineEntity ?: return

                        val baseCtrl = (if (targetPoly.controlPoints.isNotEmpty()) targetPoly.controlPoints else targetPoly.points).toMutableList()
                        val baseFlags = List(baseCtrl.size) { i -> targetPoly.arcControlFlags.getOrElse(i) { false } }
                        var movedAny = false
                        for (idx in selectedPointIndices) {
                            if (idx in baseCtrl.indices) {
                                baseCtrl[idx] = Pt2D(baseCtrl[idx].x + dx, baseCtrl[idx].y + dy)
                                movedAny = true
                            }
                        }
                        if (!movedAny) return
                        val rebuilt = rebuildEditedPolyline(targetPoly, baseCtrl, baseFlags)
                        val updatedEntities = current.entities.map { if (it.id == targetPoly.id) rebuilt else it }
                        commitModelChange(current.copy(entities = updatedEntities))
                        statusText = String.format(Locale.US, "已移动 ${selectedPointIndices.size} 个点 (ΔX=%.2f, ΔY=%.2f)", dx, dy)
                    }

                    fun applyPieceTransform(dx: Float, dy: Float, deltaAngleDeg: Float, pivotOverride: Pt2D? = null) {
                        val current0 = model ?: return
                        if (selectedId < 0 && lockedPieceGroupIds.isEmpty()) return
                        val targetGroupIds = if (lockedPieceGroupIds.isNotEmpty()) {
                            lockedPieceGroupIds
                        } else {
                            val anchor = current0.entities.firstOrNull { it.id == selectedId }
                            val locked = if (anchor != null) {
                                collectPieceGroupIds(current0.entities, anchor)
                            } else {
                                setOf(selectedId)
                            }
                            lockedPieceGroupIds = locked
                            locked
                        }
                        val current = ensureShadowSnapshotForGroup(current0, targetGroupIds)
                        val pivot = pivotOverride ?: (transformPivot ?: computeGroupAnchor(current.entities, targetGroupIds))

                        val updatedEntities = current.entities.map { ent ->
                            if (ent.id in targetGroupIds) {
                                transformEntity(ent, dx, dy, pivot, deltaAngleDeg)
                            } else {
                                ent
                            }
                        }
                        val nextPivot = Pt2D(pivot.x + dx, pivot.y + dy)
                        transformPivot = nextPivot
                        val b = computeBounds(updatedEntities)
                        model = current.copy(
                            entities = updatedEntities,
                            minX = b[0],
                            minY = b[1],
                            maxX = b[2],
                            maxY = b[3]
                        )
                    }

                    fun applyPieceFlip(flipHorizontalX: Boolean) {
                        val current0 = model ?: return
                        if (selectedId < 0 && lockedPieceGroupIds.isEmpty()) return
                        val targetGroupIds = if (lockedPieceGroupIds.isNotEmpty()) {
                            lockedPieceGroupIds
                        } else {
                            val anchor = current0.entities.firstOrNull { it.id == selectedId }
                            val locked = if (anchor != null) {
                                collectPieceGroupIds(current0.entities, anchor)
                            } else {
                                setOf(selectedId)
                            }
                            lockedPieceGroupIds = locked
                            locked
                        }
                        undoStack = undoStack + current0
                        redoStack = emptyList()
                        val current = ensureShadowSnapshotForGroup(current0, targetGroupIds)
                        val pivot = transformPivot ?: computeGroupAnchor(current.entities, targetGroupIds)

                        val updatedEntities = current.entities.map { ent ->
                            if (ent.id in targetGroupIds) {
                                flipEntity(ent, pivot, flipHorizontalX)
                            } else {
                                ent
                            }
                        }
                        transformPivot = computeGroupAnchor(updatedEntities, targetGroupIds)
                        val b = computeBounds(updatedEntities)
                        model = current.copy(
                            entities = updatedEntities,
                            minX = b[0],
                            minY = b[1],
                            maxX = b[2],
                            maxY = b[3]
                        )
                        statusText = if (flipHorizontalX) "已左右翻转该裁片" else "已上下翻转该裁片"
                    }

                    fun resetAllPiecesToShadowPosition() {
                        val current = model ?: return
                        if (current.entities.isEmpty()) return

                        undoStack = undoStack + current
                        redoStack = emptyList()

                        val updatedEntities = current.entities.map { ent ->
                            val initEnt = allInitialEntities[ent.id]
                            if (initEnt != null) {
                                if (initEnt is DxfEntity.PolylineEntity) {
                                    val curPoly = ent as? DxfEntity.PolylineEntity
                                    val sPts = curPoly?.shadowPoints?.takeIf { it.isNotEmpty() } ?: initEnt.points.toList()
                                    val sCtrl = curPoly?.shadowControlPoints?.takeIf { it.isNotEmpty() } ?: initEnt.controlPoints.toList()
                                    initEnt.copy(
                                        points = initEnt.points.toList(),
                                        controlPoints = initEnt.controlPoints.toList(),
                                        showShadow = false,
                                        shadowPoints = sPts,
                                        shadowControlPoints = sCtrl
                                    )
                                } else {
                                    initEnt
                                }
                            } else if (ent is DxfEntity.PolylineEntity && ent.shadowPoints.isNotEmpty()) {
                                ent.copy(
                                    points = ent.shadowPoints.toList(),
                                    controlPoints = if (ent.shadowControlPoints.isNotEmpty()) ent.shadowControlPoints.toList() else ent.shadowPoints.toList(),
                                    showShadow = false
                                )
                            } else {
                                ent
                            }
                        }

                        if (lockedPieceGroupIds.isNotEmpty()) {
                            transformPivot = computeGroupAnchor(updatedEntities, lockedPieceGroupIds)
                        }
                        alignPickMode = false
                        alignPts = emptyList()
                        val b = computeBounds(updatedEntities)
                        model = current.copy(
                            entities = updatedEntities,
                            minX = b[0],
                            minY = b[1],
                            maxX = b[2],
                            maxY = b[3]
                        )
                        statusText = "所有裁片及内部线已全部归位"
                    }

                    fun applyTwoPointPieceAlignment(pts: List<Pt2D>) {
                        if (pts.size < 4) return
                        val current0 = model ?: return
                        if (selectedId < 0 && lockedPieceGroupIds.isEmpty()) return
                        val targetGroupIds = if (lockedPieceGroupIds.isNotEmpty()) {
                            lockedPieceGroupIds
                        } else {
                            val anchor = current0.entities.firstOrNull { it.id == selectedId }
                            val locked = if (anchor != null) {
                                collectPieceGroupIds(current0.entities, anchor)
                            } else {
                                setOf(selectedId)
                            }
                            lockedPieceGroupIds = locked
                            locked
                        }

                        val a1 = pts[0]
                        val a2 = pts[1]
                        val b1 = pts[2]
                        val b2 = pts[3]

                        val vecA = hypot((a2.x - a1.x).toDouble(), (a2.y - a1.y).toDouble())
                        val vecB = hypot((b2.x - b1.x).toDouble(), (b2.y - b1.y).toDouble())

                        val angleDeltaDeg = if (vecA > 1e-4 && vecB > 1e-4) {
                            val angA = Math.toDegrees(atan2((a2.y - a1.y).toDouble(), (a2.x - a1.x).toDouble()))
                            val angB = Math.toDegrees(atan2((b2.y - b1.y).toDouble(), (b2.x - b1.x).toDouble()))
                            var diff = (angB - angA).toFloat()
                            while (diff > 180f) diff -= 360f
                            while (diff < -180f) diff += 360f
                            diff
                        } else {
                            0f
                        }

                        val rotatedA1 = if (abs(angleDeltaDeg) > 1e-6f) rotatePointAround(a1, a1, angleDeltaDeg) else a1
                        val dx = b1.x - rotatedA1.x
                        val dy = b1.y - rotatedA1.y

                        commitModelChange(current0)
                        val current = ensureShadowSnapshotForGroup(current0, targetGroupIds)
                        val updatedEntities = current.entities.map { ent ->
                            if (ent.id in targetGroupIds) {
                                transformEntity(ent, dx, dy, a1, angleDeltaDeg)
                            } else {
                                ent
                            }
                        }
                        transformPivot = computeGroupAnchor(updatedEntities, targetGroupIds)
                        alignPickMode = false
                        alignPts = emptyList()
                        activePieceSubMode = PieceToolSubMode.SELECT_PIECE
                        val b = computeBounds(updatedEntities)
                        model = current.copy(
                            entities = updatedEntities,
                            minX = b[0],
                            minY = b[1],
                            maxX = b[2],
                            maxY = b[3]
                        )
                        statusText = String.format(Locale.US, "定位完成：P1->P3，旋转 %+.1f°", angleDeltaDeg)
                    }

                    fun loadDxfUri(uri: Uri, sourceUnit: LengthUnit) {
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
                                val ratio = sourceUnit.mmFactor / currentUnit.mmFactor
                                val parsed = scaleModel(rawParsed, ratio)
                                model = parsed
                                allInitialEntities = parsed.entities.associateBy { it.id }
                                undoStack = emptyList()
                                redoStack = emptyList()
                                selectedId = -1
                                selectedOuterPieceIds = emptySet()
                                lockedPieceGroupIds = emptySet()
                                selectedControlIdx = null
                                selectedPointIndices = emptySet()
                                pointToolSubMode = PointToolSubMode.NONE
                                transformPivot = null
                                alignPickMode = false
                                alignPts = emptyList()
                                measureStart = null
                                measureEnd = null
                                measuredSegments = emptyList()
                                measuredAreas = emptyList()
                                dividedMarkers = emptyList()
                                divideTwoPtStart = null
                                pendingDivideTwoPtEnd = null
                                showMeasuredLabels = true
                                drawPoints = emptyList()
                                snappedPoint = null
                                activeTool = CanvasTool.PIECE_TOOL
                                activePieceSubMode = PieceToolSubMode.SELECT_PIECE
                                activeLineSubMode = LineToolSubMode.SELECT_LINE
                                fitCounter++
                                val textCount = parsed.entities.count { it is DxfEntity.TextEntity }
                                statusText = when {
                                    parsed.isBinaryDxf -> "二进制 DXF 暂不支持"
                                    parsed.entities.isEmpty() && zipSession?.isProprietaryGerber == true ->
                                        zipSession?.diagnosticNote ?: "专有二进制 Gerber 包，轮廓无法读取"
                                    parsed.entities.isEmpty() -> "未解析出图元 (0 个)"
                                    isZip -> {
                                        val activeEntries = zipSession?.parsedEntryCount ?: 0
                                        val totalEntries = zipSession?.entries?.size ?: 0
                                        "ZIP($activeEntries/$totalEntries) | 图元: ${parsed.entities.size}"
                                    }
                                    else -> "按 ${sourceUnit.label} 读入 -> ${currentUnit.label} | 图元: ${parsed.entities.size} (文字: $textCount)"
                                }
                            } ?: run {
                                statusText = "无法读取该文件"
                            }
                        } catch (e: Exception) {
                            statusText = "打开失败: ${e.message ?: "读取异常"}"
                        }
                    }

                    fun prepareUriForOpen(uri: Uri) {
                        try {
                            contentResolver.takePersistableUriPermission(
                                uri,
                                Intent.FLAG_GRANT_READ_URI_PERMISSION
                            )
                        } catch (_: SecurityException) {
                        }
                        var isZip = false
                        var detectedUnit: LengthUnit? = null
                        var note = ""
                        try {
                            contentResolver.openInputStream(uri)?.use { stream ->
                                val rawBytes = DxfParser.readAllBytes(stream)
                                isZip = isZipBytesOrUri(this@MainActivity, uri, rawBytes)
                                if (!isZip) {
                                    val det = DxfParser.detectInsUnitsFromBytes(rawBytes)
                                    detectedUnit = det.first
                                    note = det.second
                                }
                            }
                        } catch (_: Exception) {
                        }
                        if (isZip) {
                            loadDxfUri(uri, currentUnit)
                            return
                        }
                        pendingUri = uri
                        pendingOpenUnit = detectedUnit ?: currentUnit
                        detectedUnitNote = note
                        showUnitPickerDialog = true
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
                                statusText = "已另存GERBER ZIP"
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
                                    DxfParser.exportDxf(current, currentUnit, out)
                                }
                                statusText = "已另存DXF（输出单位: mm）"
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
                                statusText = "已另存1:1PDF"
                            } catch (e: Exception) {
                                statusText = "另存1:1PDF失败: ${e.message ?: ""}"
                            }
                        }
                    }

                    val picker = rememberLauncherForActivityResult(
                        contract = ActivityResultContracts.OpenDocument()
                    ) { uri: Uri? ->
                        if (uri != null) {
                            prepareUriForOpen(uri)
                        }
                    }

                    LaunchedEffect(incomingUri) {
                        if (incomingUri != null) {
                            prepareUriForOpen(incomingUri)
                        }
                    }

                    val selectedEntity = remember(model, selectedId) {
                        model?.entities?.firstOrNull { it.id == selectedId }
                    }

                    val dialogTextFieldColors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        cursorColor = Color(0xFF38BDF8),
                        focusedBorderColor = Color(0xFF38BDF8),
                        unfocusedBorderColor = Color(0xFF64748B),
                        focusedLabelColor = Color(0xFF38BDF8),
                        unfocusedLabelColor = Color(0xFFCBD5E1),
                        focusedContainerColor = Color(0xFF0F172A),
                        unfocusedContainerColor = Color(0xFF0F172A)
                    )

                    if (showSeamWidthDialog) {
                        Dialog(onDismissRequest = { showSeamWidthDialog = false }) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = Color(0xFF1E293B),
                                modifier = Modifier.width(248.dp)
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "设置缝份宽度 (${currentUnit.label})",
                                        color = Color.White,
                                        fontSize = 14.sp
                                    )
                                    OutlinedTextField(
                                        value = seamWidthInput,
                                        onValueChange = { raw ->
                                            seamWidthInput = raw.filter { it.isDigit() || it == '.' }
                                        },
                                        singleLine = true,
                                        textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                                        colors = dialogTextFieldColors,
                                        label = { Text("缝份宽度 (默认 1cm)", fontSize = 11.sp) },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End
                                    ) {
                                        TextButton(
                                            onClick = { showSeamWidthDialog = false },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                        ) {
                                            Text("取消", fontSize = 12.sp, color = Color(0xFF94A3B8))
                                        }
                                        TextButton(
                                            onClick = {
                                                val v = seamWidthInput.toFloatOrNull()
                                                if (v != null && v >= 0f) {
                                                    seamAllowanceMm = v * currentUnit.mmFactor
                                                    val curPiece = selectedEntity as? DxfEntity.PolylineEntity
                                                    if (curPiece != null && isOuterSolidEntity(curPiece)) {
                                                        applySeamAllowanceToPiece(curPiece, v)
                                                    } else {
                                                        statusText = String.format(Locale.US, "默认缝份已设为 %.2f %s，点实线添加", v, currentUnit.label)
                                                    }
                                                    showSeamWidthDialog = false
                                                } else {
                                                    statusText = "请输入有效缝份数值"
                                                }
                                            },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                        ) {
                                            Text("确定", fontSize = 12.sp, color = Color(0xFF38BDF8))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (showPieceMoveDialog) {
                        Dialog(onDismissRequest = { showPieceMoveDialog = false }) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = Color(0xFF1E293B),
                                modifier = Modifier.width(276.dp)
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "移动裁片 (${currentUnit.label})",
                                        color = Color.White,
                                        fontSize = 14.sp
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        OutlinedTextField(
                                            value = pieceMoveXInput,
                                            onValueChange = { raw ->
                                                pieceMoveXInput = raw.filter { it.isDigit() || it == '.' || it == '-' }
                                            },
                                            singleLine = true,
                                            textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                                            colors = dialogTextFieldColors,
                                            label = { Text("X 偏移", fontSize = 11.sp) },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            modifier = Modifier.weight(1f)
                                        )
                                        OutlinedTextField(
                                            value = pieceMoveYInput,
                                            onValueChange = { raw ->
                                                pieceMoveYInput = raw.filter { it.isDigit() || it == '.' || it == '-' }
                                            },
                                            singleLine = true,
                                            textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                                            colors = dialogTextFieldColors,
                                            label = { Text("Y 偏移", fontSize = 11.sp) },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    OutlinedTextField(
                                        value = pieceMoveDistInput,
                                        onValueChange = { raw ->
                                            pieceMoveDistInput = raw.filter { it.isDigit() || it == '.' || it == '-' }
                                        },
                                        singleLine = true,
                                        textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                                        colors = dialogTextFieldColors,
                                        label = { Text("距离 (配合方向)", fontSize = 11.sp) },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        MoveDirection4.entries.forEach { dir ->
                                            val chosen = pieceMoveDir == dir
                                            Button(
                                                onClick = { pieceMoveDir = dir },
                                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = if (chosen) Color(0xFF0284C7) else Color(0xFF334155),
                                                    contentColor = Color.White
                                                ),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .height(30.dp)
                                            ) {
                                                Text(dir.label, fontSize = 12.sp)
                                            }
                                        }
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End
                                    ) {
                                        TextButton(
                                            onClick = { showPieceMoveDialog = false },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                        ) {
                                            Text("取消", fontSize = 12.sp, color = Color(0xFF94A3B8))
                                        }
                                        TextButton(
                                            onClick = {
                                                val distV = pieceMoveDistInput.toFloatOrNull()
                                                val xV = pieceMoveXInput.toFloatOrNull()
                                                val yV = pieceMoveYInput.toFloatOrNull()
                                                val dx: Float
                                                val dy: Float
                                                if (distV != null && abs(distV) > 1e-5f) {
                                                    dx = pieceMoveDir.ux * distV
                                                    dy = pieceMoveDir.uy * distV
                                                } else {
                                                    dx = xV ?: 0f
                                                    dy = yV ?: 0f
                                                }
                                                if (abs(dx) > 1e-5f || abs(dy) > 1e-5f) {
                                                    model?.let { commitModelChange(it) }
                                                    applyPieceTransform(dx, dy, 0f)
                                                    statusText = String.format(Locale.US, "已移动裁片 (ΔX=%.2f, ΔY=%.2f %s)", dx, dy, currentUnit.label)
                                                }
                                                showPieceMoveDialog = false
                                            },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                        ) {
                                            Text("确定", fontSize = 12.sp, color = Color(0xFF38BDF8))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (showPieceRotateDialog) {
                        Dialog(onDismissRequest = { showPieceRotateDialog = false }) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = Color(0xFF1E293B),
                                modifier = Modifier.width(268.dp)
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "旋转样片 (点击角度直接执行)",
                                        color = Color.White,
                                        fontSize = 14.sp
                                    )
                                    val angleOptions = listOf(45f, 90f, 180f, -45f, -90f, -180f)
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            angleOptions.take(3).forEach { deg ->
                                                Button(
                                                    onClick = {
                                                        model?.let { commitModelChange(it) }
                                                        applyPieceTransform(0f, 0f, deg)
                                                        statusText = "已旋转 ${deg.toInt()}°"
                                                        showPieceRotateDialog = false
                                                    },
                                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                                                    colors = ButtonDefaults.buttonColors(
                                                        containerColor = Color(0xFF0284C7),
                                                        contentColor = Color.White
                                                    ),
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .height(34.dp)
                                                ) {
                                                    Text("+${deg.toInt()}°", fontSize = 12.sp)
                                                }
                                            }
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            angleOptions.drop(3).forEach { deg ->
                                                Button(
                                                    onClick = {
                                                        model?.let { commitModelChange(it) }
                                                        applyPieceTransform(0f, 0f, deg)
                                                        statusText = "已旋转 ${deg.toInt()}°"
                                                        showPieceRotateDialog = false
                                                    },
                                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                                                    colors = ButtonDefaults.buttonColors(
                                                        containerColor = Color(0xFF334155),
                                                        contentColor = Color.White
                                                    ),
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .height(34.dp)
                                                ) {
                                                    Text("${deg.toInt()}°", fontSize = 12.sp)
                                                }
                                            }
                                        }
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End
                                    ) {
                                        TextButton(
                                            onClick = { showPieceRotateDialog = false },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                        ) {
                                            Text("关闭", fontSize = 12.sp, color = Color(0xFF94A3B8))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (showPieceFlipDialog) {
                        Dialog(onDismissRequest = { showPieceFlipDialog = false }) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = Color(0xFF1E293B),
                                modifier = Modifier.width(248.dp)
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "翻转裁片",
                                        color = Color.White,
                                        fontSize = 14.sp
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Button(
                                            onClick = {
                                                applyPieceFlip(flipHorizontalX = true)
                                                showPieceFlipDialog = false
                                            },
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = Color(0xFF0284C7),
                                                contentColor = Color.White
                                            ),
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(36.dp)
                                        ) {
                                            Text("左右翻转", fontSize = 12.sp)
                                        }
                                        Button(
                                            onClick = {
                                                applyPieceFlip(flipHorizontalX = false)
                                                showPieceFlipDialog = false
                                            },
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = Color(0xFF0D9488),
                                                contentColor = Color.White
                                            ),
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(36.dp)
                                        ) {
                                            Text("上下翻转", fontSize = 12.sp)
                                        }
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End
                                    ) {
                                        TextButton(
                                            onClick = { showPieceFlipDialog = false },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                        ) {
                                            Text("取消", fontSize = 12.sp, color = Color(0xFF94A3B8))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (showPointMoveDialog) {
                        Dialog(onDismissRequest = { showPointMoveDialog = false }) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = Color(0xFF1E293B),
                                modifier = Modifier.width(276.dp)
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "移动已选 ${selectedPointIndices.size} 个点 (${currentUnit.label})",
                                        color = Color.White,
                                        fontSize = 14.sp
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        OutlinedTextField(
                                            value = pointMoveXInput,
                                            onValueChange = { raw ->
                                                pointMoveXInput = raw.filter { it.isDigit() || it == '.' || it == '-' }
                                            },
                                            singleLine = true,
                                            textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                                            colors = dialogTextFieldColors,
                                            label = { Text("X 偏移", fontSize = 11.sp) },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            modifier = Modifier.weight(1f)
                                        )
                                        OutlinedTextField(
                                            value = pointMoveYInput,
                                            onValueChange = { raw ->
                                                pointMoveYInput = raw.filter { it.isDigit() || it == '.' || it == '-' }
                                            },
                                            singleLine = true,
                                            textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                                            colors = dialogTextFieldColors,
                                            label = { Text("Y 偏移", fontSize = 11.sp) },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    OutlinedTextField(
                                        value = pointMoveDistInput,
                                        onValueChange = { raw ->
                                            pointMoveDistInput = raw.filter { it.isDigit() || it == '.' || it == '-' }
                                        },
                                        singleLine = true,
                                        textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                                        colors = dialogTextFieldColors,
                                        label = { Text("距离 (配合方向)", fontSize = 11.sp) },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        MoveDirection4.entries.forEach { dir ->
                                            val chosen = pointMoveDir == dir
                                            Button(
                                                onClick = { pointMoveDir = dir },
                                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = if (chosen) Color(0xFF0284C7) else Color(0xFF334155),
                                                    contentColor = Color.White
                                                ),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .height(30.dp)
                                            ) {
                                                Text(dir.label, fontSize = 12.sp)
                                            }
                                        }
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End
                                    ) {
                                        TextButton(
                                            onClick = { showPointMoveDialog = false },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                        ) {
                                            Text("取消", fontSize = 12.sp, color = Color(0xFF94A3B8))
                                        }
                                        TextButton(
                                            onClick = {
                                                val distV = pointMoveDistInput.toFloatOrNull()
                                                val xV = pointMoveXInput.toFloatOrNull()
                                                val yV = pointMoveYInput.toFloatOrNull()
                                                val dx: Float
                                                val dy: Float
                                                if (distV != null && abs(distV) > 1e-5f) {
                                                    dx = pointMoveDir.ux * distV
                                                    dy = pointMoveDir.uy * distV
                                                } else {
                                                    dx = xV ?: 0f
                                                    dy = yV ?: 0f
                                                }
                                                if (abs(dx) > 1e-5f || abs(dy) > 1e-5f) {
                                                    applyMoveSelectedPointsByDelta(dx, dy)
                                                }
                                                showPointMoveDialog = false
                                            },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                        ) {
                                            Text("确定", fontSize = 12.sp, color = Color(0xFF38BDF8))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (showColorPaletteDialog) {
                        Dialog(onDismissRequest = { showColorPaletteDialog = false }) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = Color(0xFF1E293B),
                                modifier = Modifier.width(248.dp)
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "选择颜色",
                                        color = Color.White,
                                        fontSize = 14.sp
                                    )
                                    val rows = DrawColorPreset.entries.chunked(3)
                                    rows.forEach { rowPresets ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            rowPresets.forEach { preset ->
                                                val selected = preset == activeColorPreset
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .clip(RoundedCornerShape(8.dp))
                                                        .background(if (selected) Color(0xFF0284C7) else Color(0xFF0F172A))
                                                        .clickable {
                                                            applyLineColorToSelectedEntity(preset)
                                                            showColorPaletteDialog = false
                                                        }
                                                        .padding(horizontal = 6.dp, vertical = 6.dp)
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .size(14.dp)
                                                            .clip(CircleShape)
                                                            .background(preset.color)
                                                            .border(1.dp, Color.White, CircleShape)
                                                    )
                                                    Text(
                                                        text = preset.label,
                                                        color = Color.White,
                                                        fontSize = 12.sp
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End
                                    ) {
                                        TextButton(
                                            onClick = { showColorPaletteDialog = false },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                        ) {
                                            Text("关闭", fontSize = 12.sp, color = Color(0xFF94A3B8))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (showUnitPickerDialog) {
                        AlertDialog(
                            onDismissRequest = {
                                showUnitPickerDialog = false
                                pendingUri = null
                            },
                            title = { Text("确认文件原始单位") },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(
                                        text = if (detectedUnitNote.isNotEmpty()) {
                                            "文件头识别: $detectedUnitNote\n如与实际不符，可手动切换为毫米(mm)、厘米(cm)或英寸(inch)："
                                        } else {
                                            "请确认该 DXF 文件绘制时使用的原始单位："
                                        },
                                        fontSize = 14.sp
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        LengthUnit.entries.forEach { u ->
                                            Button(
                                                onClick = { pendingOpenUnit = u },
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = if (pendingOpenUnit == u) Color(0xFF0284C7) else Color(0xFF334155),
                                                    contentColor = Color.White
                                                )
                                            ) {
                                                Text(u.label)
                                            }
                                        }
                                    }
                                }
                            },
                            confirmButton = {
                                TextButton(
                                    onClick = {
                                        val target = pendingUri
                                        showUnitPickerDialog = false
                                        pendingUri = null
                                        if (target != null) {
                                            loadDxfUri(target, pendingOpenUnit)
                                        }
                                    }
                                ) {
                                    Text("确认打开")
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

                    if (showShapeSizeDialog) {
                        val isPieceMode = activeTool == CanvasTool.PIECE_TOOL
                        val isRect = if (isPieceMode) activePieceSubMode == PieceToolSubMode.PIECE_RECTANGLE else activeLineSubMode == LineToolSubMode.RECTANGLE
                        val isCirc = if (isPieceMode) activePieceSubMode == PieceToolSubMode.PIECE_CIRCLE else activeLineSubMode == LineToolSubMode.CIRCLE
                        val titleStr = when {
                            isPieceMode && isRect -> "新建矩形裁片 (${currentUnit.label})"
                            isPieceMode && isCirc -> "新建圆形裁片 (${currentUnit.label})"
                            isPieceMode -> "新建多边形裁片 (${currentUnit.label})"
                            isRect -> "创建矩形 (${currentUnit.label})"
                            isCirc -> "创建圆 (${currentUnit.label})"
                            else -> "创建正多边形 (${currentUnit.label})"
                        }
                        Dialog(onDismissRequest = { showShapeSizeDialog = false }) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = Color(0xFF1E293B),
                                modifier = Modifier.width(248.dp)
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = titleStr,
                                        color = Color.White,
                                        fontSize = 14.sp
                                    )
                                    if (isRect) {
                                        OutlinedTextField(
                                            value = shapeWidthInput,
                                            onValueChange = { raw ->
                                                shapeWidthInput = raw.filter { it.isDigit() || it == '.' }
                                            },
                                            singleLine = true,
                                            textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                                            colors = dialogTextFieldColors,
                                            label = { Text("长 (${currentUnit.label})", fontSize = 11.sp) },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        OutlinedTextField(
                                            value = shapeHeightInput,
                                            onValueChange = { raw ->
                                                shapeHeightInput = raw.filter { it.isDigit() || it == '.' }
                                            },
                                            singleLine = true,
                                            textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                                            colors = dialogTextFieldColors,
                                            label = { Text("宽 (${currentUnit.label})", fontSize = 11.sp) },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    } else {
                                        OutlinedTextField(
                                            value = shapeRadiusInput,
                                            onValueChange = { raw ->
                                                shapeRadiusInput = raw.filter { it.isDigit() || it == '.' }
                                            },
                                            singleLine = true,
                                            textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                                            colors = dialogTextFieldColors,
                                            label = { Text("半径 (${currentUnit.label})", fontSize = 11.sp) },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        if (!isCirc) {
                                            OutlinedTextField(
                                                value = shapeSidesInput,
                                                onValueChange = { raw ->
                                                    shapeSidesInput = raw.filter { it.isDigit() }
                                                },
                                                singleLine = true,
                                                textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                                                colors = dialogTextFieldColors,
                                                label = { Text("边数 (默认 6)", fontSize = 11.sp) },
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                        }
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End
                                    ) {
                                        TextButton(
                                            onClick = { showShapeSizeDialog = false },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                        ) {
                                            Text("取消", fontSize = 12.sp, color = Color(0xFF94A3B8))
                                        }
                                        TextButton(
                                            onClick = {
                                                val anchor = pendingShapeAnchor ?: Pt2D(0f, 0f)
                                                val dirEnd = pendingShapeDirEnd ?: Pt2D(anchor.x + 50f, anchor.y - 50f)
                                                if (isPieceMode) {
                                                    if (isRect) {
                                                        val lenV = shapeWidthInput.toFloatOrNull()
                                                        val widV = shapeHeightInput.toFloatOrNull()
                                                        if (lenV != null && lenV > 0f && widV != null && widV > 0f) {
                                                            commitCreatedPieceShape(
                                                                pieceSubMode = activePieceSubMode,
                                                                anchor = anchor,
                                                                dirEnd = dirEnd,
                                                                rectLen = lenV,
                                                                rectWid = widV
                                                            )
                                                            showShapeSizeDialog = false
                                                        } else {
                                                            statusText = "请输入有效的长和宽"
                                                        }
                                                    } else {
                                                        val radV = shapeRadiusInput.toFloatOrNull()
                                                        val sidesV = shapeSidesInput.toIntOrNull() ?: 6
                                                        if (radV != null && radV > 0f) {
                                                            commitCreatedPieceShape(
                                                                pieceSubMode = activePieceSubMode,
                                                                anchor = anchor,
                                                                dirEnd = dirEnd,
                                                                circleRadius = radV,
                                                                polySides = sidesV
                                                            )
                                                            showShapeSizeDialog = false
                                                        } else {
                                                            statusText = "请输入有效的半径"
                                                        }
                                                    }
                                                } else {
                                                    if (isRect) {
                                                        val lenV = shapeWidthInput.toFloatOrNull()
                                                        val widV = shapeHeightInput.toFloatOrNull()
                                                        if (lenV != null && lenV > 0f && widV != null && widV > 0f) {
                                                            commitCreatedShape(
                                                                lineSubMode = activeLineSubMode,
                                                                anchor = anchor,
                                                                dirEnd = dirEnd,
                                                                rectLen = lenV,
                                                                rectWid = widV
                                                            )
                                                            showShapeSizeDialog = false
                                                        } else {
                                                            statusText = "请输入有效的长和宽"
                                                        }
                                                    } else {
                                                        val radV = shapeRadiusInput.toFloatOrNull()
                                                        val sidesV = shapeSidesInput.toIntOrNull() ?: 6
                                                        if (radV != null && radV > 0f) {
                                                            commitCreatedShape(
                                                                lineSubMode = activeLineSubMode,
                                                                anchor = anchor,
                                                                dirEnd = dirEnd,
                                                                circleRadius = radV,
                                                                polySides = sidesV
                                                            )
                                                            showShapeSizeDialog = false
                                                        } else {
                                                            statusText = "请输入有效的半径"
                                                        }
                                                    }
                                                }
                                            },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                        ) {
                                            Text("确定", fontSize = 12.sp, color = Color(0xFF38BDF8))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (showControlCountDialog) {
                        Dialog(onDismissRequest = { showControlCountDialog = false }) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = Color(0xFF1E293B),
                                modifier = Modifier.width(236.dp)
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "设置控制点数量",
                                        color = Color.White,
                                        fontSize = 14.sp
                                    )
                                    OutlinedTextField(
                                        value = controlCountInput,
                                        onValueChange = { raw ->
                                            controlCountInput = raw.filter { it.isDigit() }
                                        },
                                        singleLine = true,
                                        textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                                        colors = dialogTextFieldColors,
                                        label = { Text("数量 (≥ 2)", fontSize = 11.sp) },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End
                                    ) {
                                        TextButton(
                                            onClick = { showControlCountDialog = false },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                        ) {
                                            Text("取消", fontSize = 12.sp, color = Color(0xFF94A3B8))
                                        }
                                        TextButton(
                                            onClick = {
                                                val v = controlCountInput.toIntOrNull()
                                                if (v != null && v >= 2) {
                                                    handleApplyTargetControlCount(v)
                                                    showControlCountDialog = false
                                                } else {
                                                    statusText = "控制点数量必须 ≥ 2"
                                                }
                                            },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                        ) {
                                            Text("确定", fontSize = 12.sp, color = Color(0xFF38BDF8))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (showDrawDimensionDialog) {
                        Dialog(onDismissRequest = { showDrawDimensionDialog = false }) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = Color(0xFF1E293B),
                                modifier = Modifier.width(248.dp)
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "精准输入 (${currentUnit.label})",
                                        color = Color.White,
                                        fontSize = 14.sp
                                    )
                                    OutlinedTextField(
                                        value = drawLengthInput,
                                        onValueChange = { raw ->
                                            drawLengthInput = raw.filter { it.isDigit() || it == '.' || it == '-' }
                                        },
                                        singleLine = true,
                                        textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                                        colors = dialogTextFieldColors,
                                        label = { Text("长度 / 沿边距离", fontSize = 11.sp) },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        OutlinedTextField(
                                            value = drawDxInput,
                                            onValueChange = { raw ->
                                                drawDxInput = raw.filter { it.isDigit() || it == '.' || it == '-' }
                                            },
                                            singleLine = true,
                                            textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                                            colors = dialogTextFieldColors,
                                            label = { Text("X 偏移", fontSize = 11.sp) },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            modifier = Modifier.weight(1f)
                                        )
                                        OutlinedTextField(
                                            value = drawDyInput,
                                            onValueChange = { raw ->
                                                drawDyInput = raw.filter { it.isDigit() || it == '.' || it == '-' }
                                            },
                                            singleLine = true,
                                            textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                                            colors = dialogTextFieldColors,
                                            label = { Text("Y 偏移", fontSize = 11.sp) },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End
                                    ) {
                                        TextButton(
                                            onClick = { showDrawDimensionDialog = false },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                        ) {
                                            Text("取消", fontSize = 12.sp, color = Color(0xFF94A3B8))
                                        }
                                        TextButton(
                                            onClick = {
                                                val lenV = drawLengthInput.toFloatOrNull()
                                                val dxV = drawDxInput.toFloatOrNull()
                                                val dyV = drawDyInput.toFloatOrNull()
                                                if (lenV != null || dxV != null || dyV != null) {
                                                    applyDimensionOrXyInDrawing(lenV, dxV, dyV)
                                                    showDrawDimensionDialog = false
                                                } else {
                                                    statusText = "请输入有效的长度或 X/Y 数值"
                                                }
                                            },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                        ) {
                                            Text("确定", fontSize = 12.sp, color = Color(0xFF38BDF8))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (showDivideDialog) {
                        Dialog(onDismissRequest = {
                            showDivideDialog = false
                            pendingDivideSegment = null
                            pendingDivideTwoPtEnd = null
                        }) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = Color(0xFF1E293B),
                                modifier = Modifier.width(236.dp)
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "输入等分份数",
                                        color = Color.White,
                                        fontSize = 14.sp
                                    )
                                    OutlinedTextField(
                                        value = divideCountInput,
                                        onValueChange = { raw ->
                                            divideCountInput = raw.filter { it.isDigit() }
                                        },
                                        singleLine = true,
                                        textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                                        colors = dialogTextFieldColors,
                                        label = { Text("份数 (2~200)", fontSize = 11.sp) },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End
                                    ) {
                                        TextButton(
                                            onClick = {
                                                showDivideDialog = false
                                                pendingDivideSegment = null
                                                pendingDivideTwoPtEnd = null
                                            },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                        ) {
                                            Text("取消", fontSize = 12.sp, color = Color(0xFF94A3B8))
                                        }
                                        TextButton(
                                            onClick = {
                                                val n = divideCountInput.toIntOrNull()
                                                if (n != null && n in 2..200) {
                                                    val seg = pendingDivideSegment
                                                    val pA = divideTwoPtStart
                                                    val pB = pendingDivideTwoPtEnd
                                                    if (seg != null) {
                                                        applyOnLineDivision(seg, n)
                                                    } else if (pA != null && pB != null) {
                                                        applyTwoPointDivision(pA, pB, n)
                                                    }
                                                    showDivideDialog = false
                                                    pendingDivideSegment = null
                                                    divideTwoPtStart = null
                                                    pendingDivideTwoPtEnd = null
                                                } else {
                                                    statusText = "请输入 2 到 200 之间的整数"
                                                }
                                            },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                        ) {
                                            Text("确定", fontSize = 12.sp, color = Color(0xFF38BDF8))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    val singleLineStatus = remember(statusText, selectedEntity, currentUnit) {
                        val raw = if (selectedEntity != null) {
                            "$statusText | ${formatEntityDetail(selectedEntity, currentUnit)}"
                        } else {
                            statusText
                        }
                        raw.replace("\n", " ").replace("\r", " ")
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color(0xFF0B1120))
                            .statusBarsPadding()
                            .navigationBarsPadding()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color(0xFF111827))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Button(
                                onClick = {
                                    picker.launch(
                                        arrayOf(
                                            "application/dxf",
                                            "application/x-dxf",
                                            "application/zip",
                                            "application/x-zip-compressed",
                                            "application/octet-stream",
                                            "text/plain",
                                            "*/*"
                                        )
                                    )
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(36.dp)
                            ) {
                                Text("打开", fontSize = 13.sp, maxLines = 1)
                            }
                            Button(
                                onClick = {
                                    val prevUnit = currentUnit
                                    val nextUnit = prevUnit.next()
                                    val ratio = prevUnit.mmFactor / nextUnit.mmFactor
                                    model?.let { current ->
                                        model = scaleModel(current, ratio)
                                        allInitialEntities = allInitialEntities.mapValues { (_, ent) ->
                                            scaleModel(DxfModel(listOf(ent), 0f, 0f, 0f, 0f), ratio).entities.first()
                                        }
                                        undoStack = undoStack.map { scaleModel(it, ratio) }
                                        redoStack = redoStack.map { scaleModel(it, ratio) }
                                        measureStart = measureStart?.let { Pt2D(it.x * ratio, it.y * ratio) }
                                        measureEnd = measureEnd?.let { Pt2D(it.x * ratio, it.y * ratio) }
                                        measuredSegments = measuredSegments.map { seg ->
                                            seg.copy(
                                                pathPoints = seg.pathPoints.map { Pt2D(it.x * ratio, it.y * ratio) },
                                                length = seg.length * ratio
                                            )
                                        }
                                        measuredAreas = measuredAreas.map { ar ->
                                            val newArea = ar.area * ratio * ratio
                                            val dispA = if (nextUnit.label == "cm") newArea / 100f else newArea
                                            ar.copy(
                                                polygonPoints = ar.polygonPoints.map { Pt2D(it.x * ratio, it.y * ratio) },
                                                area = newArea,
                                                label = String.format(Locale.US, "面积 %.2f %s²", dispA, nextUnit.label)
                                            )
                                        }
                                        dividedMarkers = dividedMarkers.map { dm ->
                                            dm.copy(
                                                p1 = dm.p1?.let { Pt2D(it.x * ratio, it.y * ratio) },
                                                p2 = dm.p2?.let { Pt2D(it.x * ratio, it.y * ratio) }
                                            )
                                        }
                                        divideTwoPtStart = divideTwoPtStart?.let { Pt2D(it.x * ratio, it.y * ratio) }
                                        drawPoints = drawPoints.map { Pt2D(it.x * ratio, it.y * ratio) }
                                        snappedPoint = snappedPoint?.let { Pt2D(it.x * ratio, it.y * ratio) }
                                        transformPivot = transformPivot?.let { Pt2D(it.x * ratio, it.y * ratio) }
                                        alignPts = alignPts.map { Pt2D(it.x * ratio, it.y * ratio) }
                                        fitCounter++
                                    }
                                    currentUnit = nextUnit
                                    statusText = "单位已换算为: ${nextUnit.label}"
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFF334155),
                                    contentColor = Color.White
                                ),
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(36.dp)
                            ) {
                                Text("单位:${currentUnit.label}", fontSize = 12.sp, maxLines = 1)
                            }
                            Button(
                                onClick = {
                                    fitCounter++
                                    statusText = "已居中适配全图"
                                },
                                enabled = model != null,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(36.dp)
                            ) {
                                Text("居中", fontSize = 13.sp, maxLines = 1)
                            }
                            Box(modifier = Modifier.weight(1f)) {
                                Button(
                                    onClick = { saveAsMenuExpanded = true },
                                    enabled = model != null,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color(0xFF0284C7),
                                        contentColor = Color.White
                                    ),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(36.dp)
                                ) {
                                    Text("另存", fontSize = 13.sp, maxLines = 1)
                                }
                                DropdownMenu(
                                    expanded = saveAsMenuExpanded,
                                    onDismissRequest = { saveAsMenuExpanded = false }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("另存GERBER") },
                                        onClick = {
                                            saveAsMenuExpanded = false
                                            saveGerberZipLauncher.launch("${currentBaseFileName}_gerber.zip")
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("另存DXF") },
                                        onClick = {
                                            saveAsMenuExpanded = false
                                            saveDxfLauncher.launch("${currentBaseFileName}.dxf")
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("另存1:1PDF") },
                                        onClick = {
                                            saveAsMenuExpanded = false
                                            savePdfLauncher.launch("${currentBaseFileName}_1to1.pdf")
                                        }
                                    )
                                }
                            }
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(26.dp)
                                .background(Color(0xFF0F172A))
                                .padding(horizontal = 10.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Text(
                                text = singleLineStatus,
                                color = Color(0xFFE2E8F0),
                                fontSize = 11.sp,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                        ) {
                            CadCanvasView(
                                model = model,
                                selectedId = selectedId,
                                lockedPieceGroupIds = lockedPieceGroupIds,
                                activePieceSubMode = activePieceSubMode,
                                onSelectPieceByTap = { tapWorld -> selectPieceAtTap(tapWorld) },
                                onSelectPiecePivotByTap = { tapWorld, snapR -> selectPiecePivotAtTap(tapWorld, snapR) },
                                onSeamAllowanceTap = { tapWorld, hitTol -> handleSeamAllowanceTap(tapWorld, hitTol) },
                                onSeamSecondFingerPrompt = {
                                    val curVal = seamAllowanceMm / currentUnit.mmFactor
                                    seamWidthInput = String.format(Locale.US, "%.2f", curVal).trimEnd('0').trimEnd('.')
                                    showSeamWidthDialog = true
                                },
                                onPieceSecondFingerPrompt = {
                                    when (activePieceSubMode) {
                                        PieceToolSubMode.SELECT_PIECE -> {
                                            pieceMoveXInput = ""
                                            pieceMoveYInput = ""
                                            pieceMoveDistInput = ""
                                            showPieceMoveDialog = true
                                        }
                                        PieceToolSubMode.ROTATE_PIECE -> {
                                            showPieceRotateDialog = true
                                        }
                                        PieceToolSubMode.FLIP_PIECE -> {
                                            showPieceFlipDialog = true
                                        }
                                        else -> Unit
                                    }
                                },
                                onSelectEntity = { id ->
                                    selectedId = id
                                    selectedControlIdx = null
                                    selectedPointIndices = emptySet()
                                    if (id >= 0 && activeTool == CanvasTool.LINE_TOOL) {
                                        val ent = model?.entities?.firstOrNull { it.id == id }
                                        if (ent != null) {
                                            activePolylineLineStyle = ent.lineStyle
                                        }
                                    }
                                },
                                showTexts = showTexts,
                                showPieceColorFill = showPieceColorFill,
                                showEndpoints = showEndpoints,
                                activeTool = activeTool,
                                activeLineSubMode = activeLineSubMode,
                                shapeDragStart = shapeDragStart,
                                shapeDragCurrent = shapeDragCurrent,
                                onShapeDragUpdate = { s, c ->
                                    shapeDragStart = s
                                    shapeDragCurrent = c
                                },
                                onShapeDragCommit = { p1, p2 ->
                                    if (activeTool == CanvasTool.PIECE_TOOL) {
                                        commitCreatedPieceShape(activePieceSubMode, p1, p2)
                                    } else {
                                        commitCreatedShape(activeLineSubMode, p1, p2)
                                    }
                                },
                                onShapeSecondFingerPrompt = { anchor, dirEnd ->
                                    pendingShapeAnchor = anchor
                                    pendingShapeDirEnd = dirEnd
                                    shapeWidthInput = ""
                                    shapeHeightInput = ""
                                    shapeRadiusInput = ""
                                    shapeSidesInput = "6"
                                    showShapeSizeDialog = true
                                },
                                onShapeInvalidArea = { isPieceMode ->
                                    statusText = if (isPieceMode) "新建裁片只能在空白区域操作" else "起点必须在裁片内部"
                                },
                                measureSubMode = measureSubMode,
                                divideSubMode = divideSubMode,
                                pointToolSubMode = pointToolSubMode,
                                selectedPointIndices = selectedPointIndices,
                                onTogglePointSelection = { idx ->
                                    selectedPointIndices = if (idx in selectedPointIndices) {
                                        selectedPointIndices - idx
                                    } else {
                                        selectedPointIndices + idx
                                    }
                                    statusText = "已选中 ${selectedPointIndices.size} 个控制点（双指点按输移动数值）"
                                },
                                onPointSecondFingerPrompt = {
                                    pointMoveXInput = ""
                                    pointMoveYInput = ""
                                    pointMoveDistInput = ""
                                    showPointMoveDialog = true
                                },
                                onTapAddControlPoint = { tapW -> handleTapAddControlPoint(tapW) },
                                onTapRemoveControlPoint = { tapW, hitR -> handleTapRemoveControlPoint(tapW, hitR) },
                                activeDrawColor = activeColorPreset.color,
                                activeLineThickness = activeLineThickness,
                                measureStart = measureStart,
                                measureEnd = measureEnd,
                                measuredSegments = measuredSegments,
                                measuredAreas = measuredAreas,
                                dividedMarkers = dividedMarkers,
                                divideTwoPtStart = divideTwoPtStart,
                                showMeasuredLabels = showMeasuredLabels,
                                unitLabel = currentUnit.label,
                                onMeasurePoint = { pt, hitSnap ->
                                    snappedPoint = if (hitSnap) pt else null
                                    if (measureStart == null || measureEnd != null) {
                                        measureStart = pt
                                        measureEnd = null
                                        statusText = "已设起点，点第二点测距"
                                    } else {
                                        measureEnd = pt
                                        val d = hypot(pt.x - measureStart!!.x, pt.y - measureStart!!.y)
                                        statusText = String.format(Locale.US, "两点距离: %.2f %s", d, currentUnit.label)
                                    }
                                },
                                onMeasureSegmentClick = { segHit ->
                                    val exists = measuredSegments.any {
                                        it.entityId == segHit.entityId && it.segIndex == segHit.segIndex
                                    }
                                    measuredSegments = if (exists) {
                                        measuredSegments.filterNot {
                                            it.entityId == segHit.entityId && it.segIndex == segHit.segIndex
                                        }
                                    } else {
                                        measuredSegments + segHit
                                    }
                                    val totalLen = measuredSegments.sumOf { it.length.toDouble() }.toFloat()
                                    statusText = if (measuredSegments.isEmpty()) {
                                        "已取消所有测量线段"
                                    } else {
                                        String.format(
                                            Locale.US,
                                            "已测 ${measuredSegments.size} 条，累计: %.2f %s",
                                            totalLen,
                                            currentUnit.label
                                        )
                                    }
                                },
                                onMeasureAreaClick = { areaHit ->
                                    val exists = measuredAreas.any { it.id == areaHit.id }
                                    measuredAreas = if (exists) {
                                        measuredAreas.filterNot { it.id == areaHit.id }
                                    } else {
                                        measuredAreas + areaHit
                                    }
                                    statusText = if (measuredAreas.isEmpty()) {
                                        "已取消所有测量面积"
                                    } else {
                                        "已测 ${measuredAreas.size} 处 | ${areaHit.label}"
                                    }
                                },
                                onDivideSegmentClick = { segHit ->
                                    pendingDivideSegment = segHit
                                    divideTwoPtStart = null
                                    pendingDivideTwoPtEnd = null
                                    divideCountInput = "2"
                                    showDivideDialog = true
                                },
                                onDivideTwoPointTap = { pt, hitSnap ->
                                    snappedPoint = if (hitSnap) pt else null
                                    val p1 = divideTwoPtStart
                                    if (p1 == null) {
                                        divideTwoPtStart = pt
                                        statusText = "已设等分起点，请点第二点"
                                    } else {
                                        pendingDivideSegment = null
                                        pendingDivideTwoPtEnd = pt
                                        divideCountInput = "2"
                                        showDivideDialog = true
                                    }
                                },
                                drawPoints = drawPoints,
                                onDrawPoint = { pt, hitSnap ->
                                    val curModel = model
                                    if (drawPoints.isEmpty() && curModel != null && findContainingPieceAtPoint(pt, curModel.entities, 2.5f) == null) {
                                        statusText = "起点必须在裁片内部"
                                        return@CadCanvasView
                                    }
                                    snappedPoint = if (hitSnap) pt else null
                                    val lastPt = drawPoints.lastOrNull()
                                    val updated = drawPoints + pt
                                    drawPoints = updated
                                    if (lastPt != null && updated.size >= 2) {
                                        val segLen = hypot(pt.x - lastPt.x, pt.y - lastPt.y)
                                        statusText = String.format(
                                            Locale.US,
                                            "已画第 ${updated.size} 点 (本段: %.2f %s)",
                                            segLen,
                                            currentUnit.label
                                        )
                                    } else {
                                        statusText = "已设起点，点下一点或点[输入]"
                                    }
                                },
                                onEditDragStart = {
                                    model?.let { current ->
                                        undoStack = undoStack + current
                                        redoStack = emptyList()
                                    }
                                },
                                onEditControlSelect = { idx ->
                                    selectedControlIdx = idx
                                    statusText = "已选控制点 #${idx + 1}"
                                },
                                onEditControlMove = { idx, newWorldPt ->
                                    val current = model ?: return@CadCanvasView
                                    val targetPoly = current.entities.firstOrNull {
                                        it.id == selectedId && it is DxfEntity.PolylineEntity
                                    } as? DxfEntity.PolylineEntity ?: return@CadCanvasView
                                    val baseCtrl = if (targetPoly.controlPoints.isNotEmpty()) {
                                        targetPoly.controlPoints.toMutableList()
                                    } else {
                                        targetPoly.points.toMutableList()
                                    }
                                    if (idx in baseCtrl.indices) {
                                        baseCtrl[idx] = newWorldPt
                                        val baseFlags = List(baseCtrl.size) { i ->
                                            targetPoly.arcControlFlags.getOrElse(i) { false }
                                        }
                                        val rebuilt = rebuildEditedPolyline(targetPoly, baseCtrl, baseFlags)
                                        val updatedEntities = current.entities.map {
                                            if (it.id == targetPoly.id) rebuilt else it
                                        }
                                        model = current.copy(entities = updatedEntities)
                                    }
                                },
                                onEditEntityMoveDelta = { wdx, wdy ->
                                    val current = model ?: return@CadCanvasView
                                    if (selectedId < 0) return@CadCanvasView
                                    val updatedEntities = current.entities.map { ent ->
                                        if (ent.id == selectedId) {
                                            transformEntity(ent, wdx, wdy, Pt2D(0f, 0f), 0f)
                                        } else {
                                            ent
                                        }
                                    }
                                    model = current.copy(entities = updatedEntities)
                                },
                                onToggleControlArcPoint = { idx ->
                                    toggleControlArcAtIndex(idx)
                                },
                                selectedControlIdxForArc = selectedControlIdx,
                                transformPivot = transformPivot,
                                alignPickMode = alignPickMode,
                                alignPts = alignPts,
                                onAlignPointPicked = { pt ->
                                    val nextPts = alignPts + pt
                                    alignPts = nextPts
                                    when (nextPts.size) {
                                        1 -> statusText = "定位: 已选源起点P1，请点源方向点P2"
                                        2 -> statusText = "定位: 已选源方向P2，请点目标起点P3"
                                        3 -> statusText = "定位: 已选目标起点P3，请点目标方向点P4"
                                        else -> applyTwoPointPieceAlignment(nextPts)
                                    }
                                },
                                onPieceDragStart = {
                                    if (!pieceDragRecorded) {
                                        model?.let { current ->
                                            undoStack = undoStack + current
                                            redoStack = emptyList()
                                            pieceDragRecorded = true
                                        }
                                    }
                                },
                                onPieceDragDelta = { wdx, wdy ->
                                    if (!pieceDragRecorded) {
                                        model?.let { current ->
                                            undoStack = undoStack + current
                                            redoStack = emptyList()
                                            pieceDragRecorded = true
                                        }
                                    }
                                    applyPieceTransform(wdx, wdy, 0f)
                                    pieceDragRecorded = false
                                },
                                snappedPoint = snappedPoint,
                                fitCounter = fitCounter,
                                modifier = Modifier.fillMaxSize()
                            )

                            val leftScrollState = rememberScrollState()
                            Column(
                                modifier = Modifier
                                    .align(Alignment.CenterStart)
                                    .padding(start = 8.dp)
                                    .verticalScroll(leftScrollState),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FloatingToolButton(
                                    label = "裁片工具",
                                    active = activeTool == CanvasTool.PIECE_TOOL,
                                    activeColor = Color(0xFF0284C7),
                                    onClick = {
                                        finishCurrentDrawing()
                                        activeTool = CanvasTool.PIECE_TOOL
                                        activePieceSubMode = PieceToolSubMode.SELECT_PIECE
                                        pointToolSubMode = PointToolSubMode.NONE
                                        selectedPointIndices = emptySet()
                                        alignPickMode = false
                                        alignPts = emptyList()
                                        if (model != null) {
                                            if (selectedOuterPieceIds.isNotEmpty()) {
                                                rebuildPieceSelectionFromOuterIds(model!!, selectedOuterPieceIds)
                                            } else {
                                                statusText = "点选裁片：第一次点选择，第二次点取消选择，可多选"
                                            }
                                        } else {
                                            statusText = "裁片工具：可在空白区域新建矩形/圆/多边形裁片"
                                        }
                                    }
                                )
                                FloatingToolButton(
                                    label = "线工具",
                                    active = activeTool == CanvasTool.LINE_TOOL,
                                    activeColor = Color(0xFF0284C7),
                                    enabled = model != null,
                                    onClick = {
                                        finishCurrentDrawing()
                                        activeTool = CanvasTool.LINE_TOOL
                                        activeLineSubMode = LineToolSubMode.SELECT_LINE
                                        pointToolSubMode = PointToolSubMode.NONE
                                        selectedPointIndices = emptySet()
                                        lockedPieceGroupIds = emptySet()
                                        alignPickMode = false
                                        alignPts = emptyList()
                                        statusText = "选择线：点选任意线条查看或修改线型"
                                    }
                                )
                                FloatingToolButton(
                                    label = "测量",
                                    active = activeTool == CanvasTool.MEASURE,
                                    activeColor = Color(0xFF0284C7),
                                    enabled = model != null,
                                    onClick = {
                                        finishCurrentDrawing()
                                        activeTool = CanvasTool.MEASURE
                                        measureSubMode = MeasureSubMode.TWO_POINTS
                                        pointToolSubMode = PointToolSubMode.NONE
                                        selectedPointIndices = emptySet()
                                        showMeasuredLabels = true
                                        lockedPieceGroupIds = emptySet()
                                        alignPickMode = false
                                        alignPts = emptyList()
                                        statusText = "两点测量：点击两点测量直线距离"
                                    }
                                )
                                FloatingToolButton(
                                    label = "点工具",
                                    active = activeTool == CanvasTool.POINT_TOOL,
                                    activeColor = Color(0xFF0284C7),
                                    enabled = model != null,
                                    onClick = {
                                        finishCurrentDrawing()
                                        activeTool = CanvasTool.POINT_TOOL
                                        pointToolSubMode = PointToolSubMode.NONE
                                        selectedPointIndices = emptySet()
                                        lockedPieceGroupIds = emptySet()
                                        alignPickMode = false
                                        alignPts = emptyList()
                                        if (selectedEntity !is DxfEntity.PolylineEntity) {
                                            statusText = "点工具：先点击任意线条显示控制点"
                                        } else {
                                            statusText = "点工具：拖动控制点，双击控制点切换弧点/折点"
                                        }
                                    }
                                )
                                FloatingToolButton(
                                    label = activeLineThickness.label,
                                    active = true,
                                    activeColor = Color(0xFF0284C7),
                                    enabled = model != null,
                                    onClick = {
                                        applyLineThicknessToSelectedOrActive(activeLineThickness.next())
                                    }
                                )
                                Button(
                                    onClick = {
                                        showColorPaletteDialog = true
                                    },
                                    enabled = model != null,
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color(0xCC1E293B),
                                        contentColor = Color.White,
                                        disabledContainerColor = Color(0x881E293B),
                                        disabledContentColor = Color(0xFF64748B)
                                    ),
                                    modifier = Modifier
                                        .width(58.dp)
                                        .height(34.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(10.dp)
                                                .clip(CircleShape)
                                                .background(activeColorPreset.color)
                                                .border(1.dp, Color.White, CircleShape)
                                        )
                                        Text(
                                            text = activeColorPreset.label,
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                                FloatingToolButton(
                                    label = if (shadowToggleEnabled) "影已开" else "影已关",
                                    active = shadowToggleEnabled,
                                    activeColor = Color(0xFF7E22CE),
                                    enabled = model != null,
                                    onClick = {
                                        val current = model ?: return@FloatingToolButton
                                        val nextEnabled = !shadowToggleEnabled
                                        shadowToggleEnabled = nextEnabled
                                        val updated = current.entities.map { ent ->
                                            if (ent is DxfEntity.PolylineEntity) {
                                                val initEnt = allInitialEntities[ent.id] as? DxfEntity.PolylineEntity
                                                val sPts = if (ent.shadowPoints.isNotEmpty()) {
                                                    ent.shadowPoints
                                                } else {
                                                    initEnt?.points?.toList() ?: ent.points.toList()
                                                }
                                                val sCtrl = if (ent.shadowControlPoints.isNotEmpty()) {
                                                    ent.shadowControlPoints
                                                } else {
                                                    initEnt?.controlPoints?.toList() ?: ent.controlPoints.toList()
                                                }
                                                ent.copy(
                                                    showShadow = nextEnabled,
                                                    shadowPoints = sPts,
                                                    shadowControlPoints = sCtrl
                                                )
                                            } else {
                                                ent
                                            }
                                        }
                                        model = current.copy(entities = updated)
                                        statusText = if (nextEnabled) "已显示影子参考轮廓" else "已隐藏影子参考轮廓"
                                    }
                                )
                            }

                            val rightScrollState = rememberScrollState()
                            Column(
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .padding(end = 8.dp)
                                    .verticalScroll(rightScrollState),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                when (activeTool) {
                                    CanvasTool.PIECE_TOOL -> {
                                        FloatingToolButton(
                                            label = "选择裁片",
                                            active = activePieceSubMode == PieceToolSubMode.SELECT_PIECE && !alignPickMode,
                                            activeColor = Color(0xFF0284C7),
                                            enabled = model != null,
                                            onClick = {
                                                activePieceSubMode = PieceToolSubMode.SELECT_PIECE
                                                alignPickMode = false
                                                alignPts = emptyList()
                                                statusText = "选择裁片：点选切换选中，单指拖移或双指输数值"
                                            }
                                        )
                                        FloatingToolButton(
                                            label = "删除裁片",
                                            active = false,
                                            activeColor = Color(0xFFDC2626),
                                            enabled = model != null && (selectedId >= 0 || lockedPieceGroupIds.isNotEmpty()),
                                            onClick = {
                                                deleteSelectedPieces()
                                            }
                                        )
                                        FloatingToolButton(
                                            label = "旋转样片",
                                            active = activePieceSubMode == PieceToolSubMode.ROTATE_PIECE,
                                            activeColor = Color(0xFF0284C7),
                                            enabled = model != null && (selectedId >= 0 || lockedPieceGroupIds.isNotEmpty()),
                                            onClick = {
                                                activePieceSubMode = PieceToolSubMode.ROTATE_PIECE
                                                alignPickMode = false
                                                alignPts = emptyList()
                                                statusText = "旋转样片：点选旋转中心点（自动吸附端点），双指点按选角度"
                                            }
                                        )
                                        FloatingToolButton(
                                            label = "翻转",
                                            active = activePieceSubMode == PieceToolSubMode.FLIP_PIECE,
                                            activeColor = Color(0xFF0284C7),
                                            enabled = model != null && (selectedId >= 0 || lockedPieceGroupIds.isNotEmpty()),
                                            onClick = {
                                                activePieceSubMode = PieceToolSubMode.FLIP_PIECE
                                                alignPickMode = false
                                                alignPts = emptyList()
                                                statusText = "翻转：双指点按选择左右翻转或上下翻转"
                                            }
                                        )
                                        FloatingToolButton(
                                            label = "归位",
                                            active = false,
                                            activeColor = Color(0xFF0284C7),
                                            enabled = model != null,
                                            onClick = {
                                                resetAllPiecesToShadowPosition()
                                            }
                                        )
                                        FloatingToolButton(
                                            label = "定位",
                                            active = alignPickMode || activePieceSubMode == PieceToolSubMode.ALIGN_PIECE,
                                            activeColor = Color(0xFFD97706),
                                            enabled = model != null && (selectedId >= 0 || lockedPieceGroupIds.isNotEmpty()),
                                            onClick = {
                                                activePieceSubMode = PieceToolSubMode.ALIGN_PIECE
                                                if (alignPickMode) {
                                                    alignPickMode = false
                                                    alignPts = emptyList()
                                                    statusText = "已退出两点定位"
                                                } else {
                                                    alignPickMode = true
                                                    alignPts = emptyList()
                                                    statusText = "定位: 请点选原裁片起点 P1"
                                                }
                                            }
                                        )
                                        FloatingToolButton(
                                            label = "矩形",
                                            active = activePieceSubMode == PieceToolSubMode.PIECE_RECTANGLE,
                                            activeColor = Color(0xFF0284C7),
                                            enabled = true,
                                            onClick = {
                                                activePieceSubMode = PieceToolSubMode.PIECE_RECTANGLE
                                                alignPickMode = false
                                                alignPts = emptyList()
                                                statusText = "矩形裁片：空白处拖动或双指输长宽(默认水平布纹+1cm缝份)"
                                            }
                                        )
                                        FloatingToolButton(
                                            label = "圆",
                                            active = activePieceSubMode == PieceToolSubMode.PIECE_CIRCLE,
                                            activeColor = Color(0xFF0284C7),
                                            enabled = true,
                                            onClick = {
                                                activePieceSubMode = PieceToolSubMode.PIECE_CIRCLE
                                                alignPickMode = false
                                                alignPts = emptyList()
                                                statusText = "圆形裁片：空白处拖动或双指输半径(默认水平布纹+1cm缝份)"
                                            }
                                        )
                                        FloatingToolButton(
                                            label = "多边形",
                                            active = activePieceSubMode == PieceToolSubMode.PIECE_POLYGON,
                                            activeColor = Color(0xFF0284C7),
                                            enabled = true,
                                            onClick = {
                                                activePieceSubMode = PieceToolSubMode.PIECE_POLYGON
                                                alignPickMode = false
                                                alignPts = emptyList()
                                                statusText = "多边形裁片：空白处拖动或双指输半径边数(默认水平布纹+1cm缝份)"
                                            }
                                        )
                                        FloatingToolButton(
                                            label = "缝份",
                                            active = activePieceSubMode == PieceToolSubMode.SEAM_ALLOWANCE,
                                            activeColor = Color(0xFF0284C7),
                                            enabled = model != null,
                                            onClick = {
                                                activePieceSubMode = PieceToolSubMode.SEAM_ALLOWANCE
                                                alignPickMode = false
                                                alignPts = emptyList()
                                                val curVal = seamAllowanceMm / currentUnit.mmFactor
                                                statusText = String.format(
                                                    Locale.US,
                                                    "缝份工具：点选实线加缝份(当前 %.2f%s)，双指点按改宽度",
                                                    curVal,
                                                    currentUnit.label
                                                )
                                            }
                                        )
                                    }

                                    CanvasTool.LINE_TOOL -> {
                                        FloatingToolButton(
                                            label = "选择线",
                                            active = activeLineSubMode == LineToolSubMode.SELECT_LINE,
                                            activeColor = Color(0xFF0284C7),
                                            enabled = model != null,
                                            onClick = {
                                                finishCurrentDrawing()
                                                activeLineSubMode = LineToolSubMode.SELECT_LINE
                                                statusText = "选择线：点选任意线条查看或修改线型"
                                            }
                                        )
                                        FloatingToolButton(
                                            label = "删线",
                                            active = false,
                                            activeColor = Color(0xFFDC2626),
                                            enabled = model != null && selectedId >= 0,
                                            onClick = {
                                                deleteSelectedEditedLine()
                                            }
                                        )
                                        FloatingToolButton(
                                            label = "移线",
                                            active = activeLineSubMode == LineToolSubMode.MOVE_LINE,
                                            activeColor = Color(0xFF0284C7),
                                            enabled = model != null,
                                            onClick = {
                                                finishCurrentDrawing()
                                                activeLineSubMode = LineToolSubMode.MOVE_LINE
                                                statusText = if (selectedId >= 0) {
                                                    "移线：直接按住并拖动所选线条移动"
                                                } else {
                                                    "移线：先点选一根线，再按住拖动移动"
                                                }
                                            }
                                        )
                                        if (activeLineSubMode == LineToolSubMode.SELECT_LINE) {
                                            PolylineLineStyle.entries.forEach { style ->
                                                FloatingToolButton(
                                                    label = style.label,
                                                    active = activePolylineLineStyle == style,
                                                    activeColor = Color(0xFF0284C7),
                                                    enabled = model != null,
                                                    onClick = {
                                                        applyLineStyleToSelectedEntity(style)
                                                    }
                                                )
                                            }
                                        }
                                        FloatingToolButton(
                                            label = "折线",
                                            active = activeLineSubMode == LineToolSubMode.POLYLINE,
                                            activeColor = Color(0xFF0284C7),
                                            enabled = model != null,
                                            onClick = {
                                                if (activeLineSubMode == LineToolSubMode.POLYLINE) {
                                                    finishCurrentDrawing()
                                                    activeLineSubMode = LineToolSubMode.SELECT_LINE
                                                } else {
                                                    activeLineSubMode = LineToolSubMode.POLYLINE
                                                    drawPoints = emptyList()
                                                    snappedPoint = null
                                                    statusText = "折线：起点须在裁片内部，点击画虚线，再点完成"
                                                }
                                            }
                                        )
                                        FloatingToolButton(
                                            label = "圆",
                                            active = activeLineSubMode == LineToolSubMode.CIRCLE,
                                            activeColor = Color(0xFF0284C7),
                                            enabled = model != null,
                                            onClick = {
                                                finishCurrentDrawing()
                                                activeLineSubMode = LineToolSubMode.CIRCLE
                                                statusText = "圆：起点须在裁片内部，单指拖动画圆或双指输半径"
                                            }
                                        )
                                        FloatingToolButton(
                                            label = "矩形",
                                            active = activeLineSubMode == LineToolSubMode.RECTANGLE,
                                            activeColor = Color(0xFF0284C7),
                                            enabled = model != null,
                                            onClick = {
                                                finishCurrentDrawing()
                                                activeLineSubMode = LineToolSubMode.RECTANGLE
                                                statusText = "矩形：起点须在裁片内部，单指拖动拉框或双指输长宽"
                                            }
                                        )
                                        FloatingToolButton(
                                            label = "多边形",
                                            active = activeLineSubMode == LineToolSubMode.POLYGON,
                                            activeColor = Color(0xFF0284C7),
                                            enabled = model != null,
                                            onClick = {
                                                finishCurrentDrawing()
                                                activeLineSubMode = LineToolSubMode.POLYGON
                                                statusText = "多边形：起点须在裁片内部，单指拖动或双指输半径边数"
                                            }
                                        )
                                        FloatingToolButton(
                                            label = "等分",
                                            active = activeLineSubMode == LineToolSubMode.DIVIDE,
                                            activeColor = Color(0xFF0284C7),
                                            enabled = model != null,
                                            onClick = {
                                                finishCurrentDrawing()
                                                activeLineSubMode = LineToolSubMode.DIVIDE
                                                divideSubMode = DivideSubMode.TWO_POINTS
                                                divideTwoPtStart = null
                                                pendingDivideTwoPtEnd = null
                                                pendingDivideSegment = null
                                                statusText = "两点等分：请点选第一点"
                                            }
                                        )
                                        if (activeLineSubMode == LineToolSubMode.DIVIDE) {
                                            FloatingToolButton(
                                                label = "两点等分",
                                                active = divideSubMode == DivideSubMode.TWO_POINTS,
                                                activeColor = Color(0xFFD97706),
                                                enabled = model != null,
                                                onClick = {
                                                    divideSubMode = DivideSubMode.TWO_POINTS
                                                    divideTwoPtStart = null
                                                    pendingDivideTwoPtEnd = null
                                                    pendingDivideSegment = null
                                                    statusText = "两点等分：请点选第一点"
                                                }
                                            )
                                            FloatingToolButton(
                                                label = "在线等分",
                                                active = divideSubMode == DivideSubMode.ON_LINE,
                                                activeColor = Color(0xFFD97706),
                                                enabled = model != null,
                                                onClick = {
                                                    divideSubMode = DivideSubMode.ON_LINE
                                                    divideTwoPtStart = null
                                                    pendingDivideTwoPtEnd = null
                                                    pendingDivideSegment = null
                                                    statusText = "在线等分：请点击要等分的线条"
                                                }
                                            )
                                        }
                                        if (activeLineSubMode == LineToolSubMode.POLYLINE) {
                                            FloatingToolButton(
                                                label = "输入",
                                                active = showDrawDimensionDialog,
                                                activeColor = Color(0xFF7C3AED),
                                                enabled = model != null,
                                                onClick = {
                                                    drawLengthInput = ""
                                                    drawDxInput = ""
                                                    drawDyInput = ""
                                                    showDrawDimensionDialog = true
                                                }
                                            )
                                            FloatingToolButton(
                                                label = "完成",
                                                active = drawPoints.size >= 2,
                                                activeColor = Color(0xFF059669),
                                                enabled = drawPoints.size >= 2,
                                                onClick = { finishCurrentDrawing() }
                                            )
                                        }
                                    }

                                    CanvasTool.MEASURE -> {
                                        FloatingToolButton(
                                            label = "两点",
                                            active = measureSubMode == MeasureSubMode.TWO_POINTS,
                                            activeColor = Color(0xFF0284C7),
                                            enabled = model != null,
                                            onClick = {
                                                measureSubMode = MeasureSubMode.TWO_POINTS
                                                showMeasuredLabels = true
                                                statusText = "两点测量：点击两点测量直线距离"
                                            }
                                        )
                                        FloatingToolButton(
                                            label = "线长",
                                            active = measureSubMode == MeasureSubMode.LINE,
                                            activeColor = Color(0xFF0284C7),
                                            enabled = model != null,
                                            onClick = {
                                                measureSubMode = MeasureSubMode.LINE
                                                showMeasuredLabels = true
                                                statusText = "线长测量：点击整根线或弧累计长度"
                                            }
                                        )
                                        FloatingToolButton(
                                            label = "面积",
                                            active = measureSubMode == MeasureSubMode.AREA,
                                            activeColor = Color(0xFF0284C7),
                                            enabled = model != null,
                                            onClick = {
                                                measureSubMode = MeasureSubMode.AREA
                                                showMeasuredLabels = true
                                                statusText = "面积测量：点击闭合裁片或区域测面积"
                                            }
                                        )
                                        FloatingToolButton(
                                            label = if (showMeasuredLabels) "隐藏数值" else "显示数值",
                                            active = showMeasuredLabels,
                                            activeColor = Color(0xFF0D9488),
                                            enabled = model != null,
                                            onClick = {
                                                showMeasuredLabels = !showMeasuredLabels
                                                statusText = if (showMeasuredLabels) "已显示测量数值" else "已隐藏测量数值"
                                            }
                                        )
                                        FloatingToolButton(
                                            label = "清除测量",
                                            active = false,
                                            activeColor = Color(0xFF475569),
                                            enabled = measureStart != null || measuredSegments.isNotEmpty() || measuredAreas.isNotEmpty(),
                                            onClick = {
                                                measureStart = null
                                                measureEnd = null
                                                measuredSegments = emptyList()
                                                measuredAreas = emptyList()
                                                snappedPoint = null
                                                statusText = "已清除所有测量标记"
                                            }
                                        )
                                    }

                                    CanvasTool.POINT_TOOL -> {
                                        val isPolySelected = selectedEntity is DxfEntity.PolylineEntity
                                        FloatingToolButton(
                                            label = "移动点",
                                            active = pointToolSubMode == PointToolSubMode.MOVE_POINTS,
                                            activeColor = Color(0xFF0284C7),
                                            enabled = isPolySelected,
                                            onClick = {
                                                if (pointToolSubMode == PointToolSubMode.MOVE_POINTS) {
                                                    pointToolSubMode = PointToolSubMode.NONE
                                                    selectedPointIndices = emptySet()
                                                    statusText = "已退出批量移动点模式"
                                                } else {
                                                    pointToolSubMode = PointToolSubMode.MOVE_POINTS
                                                    selectedPointIndices = emptySet()
                                                    statusText = "移动点：点选一个或多个控制点，再双指点按输数值"
                                                }
                                            }
                                        )
                                        FloatingToolButton(
                                            label = "增加点",
                                            active = pointToolSubMode == PointToolSubMode.ADD_BY_TAP,
                                            activeColor = Color(0xFF0284C7),
                                            enabled = isPolySelected,
                                            onClick = {
                                                if (pointToolSubMode == PointToolSubMode.ADD_BY_TAP) {
                                                    pointToolSubMode = PointToolSubMode.NONE
                                                    statusText = "已退出增加点模式"
                                                } else {
                                                    pointToolSubMode = PointToolSubMode.ADD_BY_TAP
                                                    selectedPointIndices = emptySet()
                                                    statusText = "增加点：点选线条任意位置插入控制点"
                                                }
                                            }
                                        )
                                        FloatingToolButton(
                                            label = "删除点",
                                            active = pointToolSubMode == PointToolSubMode.REMOVE_BY_TAP,
                                            activeColor = Color(0xFFDC2626),
                                            enabled = isPolySelected,
                                            onClick = {
                                                if (pointToolSubMode == PointToolSubMode.REMOVE_BY_TAP) {
                                                    pointToolSubMode = PointToolSubMode.NONE
                                                    statusText = "已退出删除点模式"
                                                } else {
                                                    pointToolSubMode = PointToolSubMode.REMOVE_BY_TAP
                                                    selectedPointIndices = emptySet()
                                                    statusText = "删除点：直接点选要移除的控制点"
                                                }
                                            }
                                        )
                                        FloatingToolButton(
                                            label = "点数量",
                                            active = showControlCountDialog,
                                            activeColor = Color(0xFF0284C7),
                                            enabled = isPolySelected,
                                            onClick = {
                                                val poly = selectedEntity as? DxfEntity.PolylineEntity
                                                val curCount = poly?.let {
                                                    if (it.controlPoints.isNotEmpty()) it.controlPoints.size else it.points.size
                                                } ?: 2
                                                controlCountInput = curCount.toString()
                                                showControlCountDialog = true
                                            }
                                        )
                                    }
                                }
                            }

                            val bottomScrollState = rememberScrollState()
                            Row(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(horizontal = 12.dp, vertical = 10.dp)
                                    .horizontalScroll(bottomScrollState),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                FloatingToolButton(
                                    label = "文字",
                                    active = showTexts,
                                    activeColor = Color(0xFF0284C7),
                                    enabled = model != null,
                                    onClick = { showTexts = !showTexts }
                                )
                                FloatingToolButton(
                                    label = "填充",
                                    active = showPieceColorFill,
                                    activeColor = Color(0xFF0D9488),
                                    enabled = model != null,
                                    onClick = {
                                        showPieceColorFill = !showPieceColorFill
                                        statusText = if (showPieceColorFill) "已开启裁片40%透明颜色填充" else "已关闭裁片颜色填充"
                                    }
                                )
                                FloatingToolButton(
                                    label = "端点",
                                    active = showEndpoints,
                                    activeColor = Color(0xFFD97706),
                                    enabled = model != null,
                                    onClick = {
                                        showEndpoints = !showEndpoints
                                        statusText = if (showEndpoints) "已显示线端点" else "已隐藏线端点"
                                    }
                                )
                                FloatingToolButton(
                                    label = "撤销",
                                    active = false,
                                    activeColor = Color(0xFF0284C7),
                                    enabled = undoStack.isNotEmpty(),
                                    onClick = {
                                        val current = model ?: return@FloatingToolButton
                                        val prev = undoStack.last()
                                        undoStack = undoStack.dropLast(1)
                                        redoStack = redoStack + current
                                        model = prev
                                        selectedControlIdx = null
                                        selectedPointIndices = emptySet()
                                        statusText = "已撤销上一步"
                                    }
                                )
                                FloatingToolButton(
                                    label = "重做",
                                    active = false,
                                    activeColor = Color(0xFF0284C7),
                                    enabled = redoStack.isNotEmpty(),
                                    onClick = {
                                        val current = model ?: return@FloatingToolButton
                                        val next = redoStack.last()
                                        redoStack = redoStack.dropLast(1)
                                        undoStack = undoStack + current
                                        model = next
                                        selectedControlIdx = null
                                        selectedPointIndices = emptySet()
                                        statusText = "已重做操作"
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