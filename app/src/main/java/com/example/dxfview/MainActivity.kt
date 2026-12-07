package com.example.dxfview

import android.content.Context
import android.graphics.Paint as AndroidPaint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.math.*

// ============================================================================
// 1. UNITS & CORE DATA MODELS
// ============================================================================

enum class CadUnit(val label: String, val shortName: String, val scaleToMm: Float, val ptPerUnit: Float) {
    MM("毫米 (mm)", "mm", 1.0f, 72f / 25.4f),
    CM("厘米 (cm)", "cm", 10.0f, 72f / 2.54f),
    INCH("英寸 (inch)", "in", 25.4f, 72f)
}

enum class ToolMode(val title: String) {
    PAN_ZOOM("平移缩放"),
    SELECT("选择图元"),
    EDIT_POINTS("编辑控制点"),
    MEASURE_SEGMENT("线段测长"),
    MEASURE_2P("两点测距"),
    DRAW_ARC_3P("三点圆弧")
}

sealed class CadEntity(
    val id: String = UUID.randomUUID().toString(),
    var layer: String = "0",
    var color: Color = Color(0xFF22C55E)
) {
    abstract fun getBoundingBox(): Rect
    abstract fun hitTest(cadPoint: Offset, tolerance: Float): Boolean
    abstract fun getControlPoints(): List<Offset>
    abstract fun updateControlPoint(index: Int, newPos: Offset)

    class Line(
        var start: Offset,
        var end: Offset,
        layer: String = "0",
        color: Color = Color(0xFF22C55E)
    ) : CadEntity(layer = layer, color = color) {
        override fun getBoundingBox(): Rect = Rect(
            min(start.x, end.x),
            min(start.y, end.y),
            max(start.x, end.x),
            max(start.y, end.y)
        )

        override fun hitTest(cadPoint: Offset, tolerance: Float): Boolean {
            return distancePointToSegment(cadPoint, start, end) <= tolerance
        }

        override fun getControlPoints(): List<Offset> = listOf(start, end)

        override fun updateControlPoint(index: Int, newPos: Offset) {
            when (index) {
                0 -> start = newPos
                1 -> end = newPos
            }
        }
    }

    class Polyline(
        val points: MutableList<Offset>,
        var isClosed: Boolean = false,
        layer: String = "0",
        color: Color = Color(0xFF22C55E)
    ) : CadEntity(layer = layer, color = color) {
        override fun getBoundingBox(): Rect {
            if (points.isEmpty()) return Rect.Zero
            var minX = Float.MAX_VALUE
            var minY = Float.MAX_VALUE
            var maxX = -Float.MAX_VALUE
            var maxY = -Float.MAX_VALUE
            for (p in points) {
                if (p.x < minX) minX = p.x
                if (p.y < minY) minY = p.y
                if (p.x > maxX) maxX = p.x
                if (p.y > maxY) maxY = p.y
            }
            return Rect(minX, minY, maxX, maxY)
        }

        override fun hitTest(cadPoint: Offset, tolerance: Float): Boolean {
            if (points.size < 2) return false
            val segCount = if (isClosed) points.size else points.size - 1
            for (i in 0 until segCount) {
                val a = points[i]
                val b = points[(i + 1) % points.size]
                if (distancePointToSegment(cadPoint, a, b) <= tolerance) return true
            }
            return false
        }

        override fun getControlPoints(): List<Offset> = points.toList()

        override fun updateControlPoint(index: Int, newPos: Offset) {
            if (index in points.indices) {
                points[index] = newPos
            }
        }
    }

    class Arc(
        var center: Offset,
        var radius: Float,
        var startAngleDeg: Float,
        var endAngleDeg: Float,
        layer: String = "0",
        color: Color = Color(0xFF22C55E)
    ) : CadEntity(layer = layer, color = color) {
        override fun getBoundingBox(): Rect = Rect(
            center.x - radius,
            center.y - radius,
            center.x + radius,
            center.y + radius
        )

        override fun hitTest(cadPoint: Offset, tolerance: Float): Boolean {
            val dist = (cadPoint - center).getDistance()
            if (abs(dist - radius) > tolerance) return false
            var angle = Math.toDegrees(atan2((cadPoint.y - center.y).toDouble(), (cadPoint.x - center.x).toDouble())).toFloat()
            if (angle < 0f) angle += 360f
            var s = startAngleDeg % 360f
            var e = endAngleDeg % 360f
            if (s < 0f) s += 360f
            if (e < 0f) e += 360f
            return if (s <= e) angle in s..e else (angle >= s || angle <= e)
        }

        override fun getControlPoints(): List<Offset> {
            val sRad = Math.toRadians(startAngleDeg.toDouble())
            val eRad = Math.toRadians(endAngleDeg.toDouble())
            val sweep = if (endAngleDeg >= startAngleDeg) endAngleDeg - startAngleDeg else (360f - startAngleDeg + endAngleDeg)
            val mRad = Math.toRadians((startAngleDeg + sweep / 2f).toDouble())
            val pStart = center + Offset((radius * cos(sRad)).toFloat(), (radius * sin(sRad)).toFloat())
            val pMid = center + Offset((radius * cos(mRad)).toFloat(), (radius * sin(mRad)).toFloat())
            val pEnd = center + Offset((radius * cos(eRad)).toFloat(), (radius * sin(eRad)).toFloat())
            return listOf(center, pStart, pMid, pEnd)
        }

        override fun updateControlPoint(index: Int, newPos: Offset) {
            when (index) {
                0 -> center = newPos
                1 -> {
                    radius = (newPos - center).getDistance()
                    var deg = Math.toDegrees(atan2((newPos.y - center.y).toDouble(), (newPos.x - center.x).toDouble())).toFloat()
                    if (deg < 0f) deg += 360f
                    startAngleDeg = deg
                }
                2 -> {
                    radius = (newPos - center).getDistance()
                }
                3 -> {
                    radius = (newPos - center).getDistance()
                    var deg = Math.toDegrees(atan2((newPos.y - center.y).toDouble(), (newPos.x - center.x).toDouble())).toFloat()
                    if (deg < 0f) deg += 360f
                    endAngleDeg = deg
                }
            }
        }
    }
}

data class SegmentMeasureKey(
    val entityId: String,
    val segmentIndex: Int
)

data class ZipEntryRecord(
    val name: String,
    val rawBytes: ByteArray
)

data class CadDocument(
    val fileName: String,
    val sourceType: String,
    val originalZipEntries: List<ZipEntryRecord> = emptyList(),
    val detectedUnitNote: String = "",
    var activeUnits: CadUnit = CadUnit.MM,
    val entities: MutableList<CadEntity> = mutableStateListOf()
)

fun distancePointToSegment(p: Offset, a: Offset, b: Offset): Float {
    val dx = b.x - a.x
    val dy = b.y - a.y
    val lenSq = dx * dx + dy * dy
    if (lenSq == 0f) return (p - a).getDistance()
    val t = (((p.x - a.x) * dx + (p.y - a.y) * dy) / lenSq).coerceIn(0f, 1f)
    val proj = Offset(a.x + t * dx, a.y + t * dy)
    return (p - proj).getDistance()
}

// ============================================================================
// 2. DXF & GERBER ACCUMARK ZIP PARSER
// ============================================================================

object CadParserHelper {

    data class InsUnitsResult(
        val code: Int?,
        val unit: CadUnit?,
        val note: String
    )

    fun detectInsUnits(dxfText: String): InsUnitsResult {
        val lines = dxfText.lineSequence().map { it.trim() }.toList()
        var inHeader = false
        var expectingInsUnits = false
        var sawCode70 = false

        var i = 0
        while (i < lines.size - 1) {
            val code = lines[i]
            val value = lines[i + 1]
            i += 2

            if (code == "0" && value == "SECTION") {
                if (i < lines.size - 1 && lines[i] == "2") {
                    inHeader = (lines[i + 1] == "HEADER")
                    i += 2
                }
                continue
            }
            if (code == "0" && value == "ENDSEC") {
                if (inHeader) break
                continue
            }
            if (inHeader && code == "0" && value == "ENTITIES") {
                break
            }

            if (inHeader) {
                if (code == "9" && value == "\$INSUNITS") {
                    expectingInsUnits = true
                    sawCode70 = false
                    continue
                }
                if (expectingInsUnits) {
                    if (code == "70") {
                        sawCode70 = true
                    } else if (sawCode70) {
                        val rawCode = value.toIntOrNull()
                        return when (rawCode) {
                            1 -> InsUnitsResult(1, CadUnit.INCH, "检测到 \$INSUNITS = 1 (英寸)")
                            4 -> InsUnitsResult(4, CadUnit.MM, "检测到 \$INSUNITS = 4 (毫米)")
                            5 -> InsUnitsResult(5, CadUnit.CM, "检测到 \$INSUNITS = 5 (厘米)")
                            0 -> InsUnitsResult(0, null, "检测到 \$INSUNITS = 0 (无单位)")
                            2 -> InsUnitsResult(2, null, "检测到 \$INSUNITS = 2 (英尺，请确认单位)")
                            6 -> InsUnitsResult(6, null, "检测到 \$INSUNITS = 6 (米，请确认单位)")
                            9 -> InsUnitsResult(9, null, "检测到 \$INSUNITS = 9 (密耳，请确认单位)")
                            else -> InsUnitsResult(rawCode, null, "未知 \$INSUNITS = ${rawCode ?: value}")
                        }
                    }
                }
            }
        }
        return InsUnitsResult(null, null, "未找到 \$INSUNITS，请手动确认单位")
    }

    fun parseDxfEntities(dxfText: String): List<CadEntity> {
        val result = mutableListOf<CadEntity>()
        val lines = dxfText.lineSequence().map { it.trim() }.toList()
        var i = 0

        while (i < lines.size - 1) {
            val code = lines[i]
            val value = lines[i + 1]

            if (code == "0" && value == "LINE") {
                i += 2
                var x1 = 0f; var y1 = 0f; var x2 = 0f; var y2 = 0f
                var layer = "0"
                while (i < lines.size - 1 && lines[i] != "0") {
                    when (lines[i]) {
                        "8" -> layer = lines[i + 1]
                        "10" -> x1 = lines[i + 1].toFloatOrNull() ?: 0f
                        "20" -> y1 = lines[i + 1].toFloatOrNull() ?: 0f
                        "11" -> x2 = lines[i + 1].toFloatOrNull() ?: 0f
                        "21" -> y2 = lines[i + 1].toFloatOrNull() ?: 0f
                    }
                    i += 2
                }
                result.add(CadEntity.Line(Offset(x1, y1), Offset(x2, y2), layer = layer))
                continue
            } else if (code == "0" && (value == "LWPOLYLINE" || value == "POLYLINE")) {
                i += 2
                val pts = mutableListOf<Offset>()
                var curX: Float? = null
                var curY: Float? = null
                var closed = false
                var layer = "0"
                while (i < lines.size - 1 && lines[i] != "0") {
                    when (lines[i]) {
                        "8" -> layer = lines[i + 1]
                        "70" -> {
                            val flag = lines[i + 1].toIntOrNull() ?: 0
                            if ((flag and 1) == 1) closed = true
                        }
                        "10" -> {
                            if (curX != null && curY != null) {
                                pts.add(Offset(curX, curY))
                            }
                            curX = lines[i + 1].toFloatOrNull() ?: 0f
                        }
                        "20" -> {
                            curY = lines[i + 1].toFloatOrNull() ?: 0f
                        }
                    }
                    i += 2
                }
                if (curX != null && curY != null) {
                    pts.add(Offset(curX, curY))
                }
                if (pts.size >= 2) {
                    result.add(CadEntity.Polyline(pts, isClosed = closed, layer = layer))
                }
                continue
            } else if (code == "0" && value == "ARC") {
                i += 2
                var cx = 0f; var cy = 0f; var radius = 0f
                var startAngle = 0f; var endAngle = 360f
                var layer = "0"
                while (i < lines.size - 1 && lines[i] != "0") {
                    when (lines[i]) {
                        "8" -> layer = lines[i + 1]
                        "10" -> cx = lines[i + 1].toFloatOrNull() ?: 0f
                        "20" -> cy = lines[i + 1].toFloatOrNull() ?: 0f
                        "40" -> radius = lines[i + 1].toFloatOrNull() ?: 0f
                        "50" -> startAngle = lines[i + 1].toFloatOrNull() ?: 0f
                        "51" -> endAngle = lines[i + 1].toFloatOrNull() ?: 360f
                    }
                    i += 2
                }
                result.add(CadEntity.Arc(Offset(cx, cy), radius, startAngle, endAngle, layer = layer))
                continue
            }
            i += 2
        }
        return result
    }

    /**
     * 解析 Gerber Accumark ZIP 归档包：
     * 1. 保留所有原始条目（.TMP 裁片数据、成分表、样板属性等）以便无损回写导出。
     * 2. 兼容包内包含 ASCII DXF/AAMA 文本，或二进制/文本形式的 Gerber .TMP 裁片轮廓提取。
     */
    fun parseGerberZipArchive(stream: InputStream): Triple<List<ZipEntryRecord>, List<CadEntity>, String> {
        val records = mutableListOf<ZipEntryRecord>()
        val extractedEntities = mutableListOf<CadEntity>()
        var unitNote = "Gerber CAD 归档包 (默认毫米/可切换单位)"

        val zis = ZipInputStream(stream)
        var entry: ZipEntry? = zis.nextEntry

        while (entry != null) {
            if (!entry.isDirectory) {
                val bytes = zis.readBytes()
                records.add(ZipEntryRecord(entry.name, bytes))

                val lowerName = entry.name.lowercase(Locale.ROOT)
                val asText = String(bytes, Charsets.ISO_8859_1)

                if (asText.contains("ENTITIES") && (asText.contains("LINE") || asText.contains("LWPOLYLINE") || asText.contains("POLYLINE"))) {
                    val utf8Text = String(bytes, Charsets.UTF_8)
                    val ins = detectInsUnits(utf8Text)
                    if (ins.unit != null) {
                        unitNote = ins.note
                    }
                    extractedEntities.addAll(parseDxfEntities(utf8Text))
                } else if (lowerName.endsWith(".tmp") || lowerName.endsWith(".gbr") || lowerName.endsWith(".ger") || lowerName.endsWith(".cut")) {
                    val pieceEntities = parseGerberTmpEntry(entry.name, bytes)
                    extractedEntities.addAll(pieceEntities)
                }
            }
            zis.closeEntry()
            entry = zis.nextEntry
        }
        return Triple(records, extractedEntities, unitNote)
    }

    /**
     * 针对 Gerber AccuMark .TMP 裁片文件（支持文本坐标块及二进制单/双精度浮点坐标轮廓扫描）提取裁片轮廓
     */
    private fun parseGerberTmpEntry(entryName: String, bytes: ByteArray): List<CadEntity> {
        val layerName = entryName.substringAfterLast('/').substringBeforeLast('.')
        val text = String(bytes, Charsets.ISO_8859_1)
        val result = mutableListOf<CadEntity>()

        // 1. 尝试文本型坐标行 (如 X...Y...D01/D02 或 成对坐标)
        val textPts = mutableListOf<Offset>()
        var scaleDivisor = 1000f
        text.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.contains("%FS")) {
                if (line.contains("25")) scaleDivisor = 100000f
                else if (line.contains("24")) scaleDivisor = 10000f
                else if (line.contains("23")) scaleDivisor = 1000f
            }
            if (line.startsWith("X") || line.startsWith("Y")) {
                val xIdx = line.indexOf('X')
                val yIdx = line.indexOf('Y')
                val dIdx = line.indexOf('D')
                val xVal = if (xIdx != -1) {
                    val end = listOf(yIdx, dIdx, line.length).filter { it > xIdx }.minOrNull() ?: line.length
                    line.substring(xIdx + 1, end).trim().toFloatOrNull()?.div(scaleDivisor)
                } else null
                val yVal = if (yIdx != -1) {
                    val end = listOf(dIdx, line.length).filter { it > yIdx }.minOrNull() ?: line.length
                    line.substring(yIdx + 1, end).trim().toFloatOrNull()?.div(scaleDivisor)
                } else null
                val op = if (dIdx != -1) line.substring(dIdx, (dIdx + 3).coerceAtMost(line.length)) else null

                if (xVal != null && yVal != null) {
                    if ((op == "D02" || op == "D2") && textPts.size >= 2) {
                        result.add(CadEntity.Polyline(textPts.toMutableList(), isClosed = false, layer = layerName))
                        textPts.clear()
                    }
                    textPts.add(Offset(xVal, yVal))
                }
            }
        }
        if (textPts.size >= 2) {
            result.add(CadEntity.Polyline(textPts.toMutableList(), isClosed = false, layer = layerName))
            return result
        }

        // 2. 针对二进制 AccuMark .TMP 裁片结构，扫描连续合理的单精度/双精度浮点坐标序列
        if (bytes.size >= 64) {
            val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val candidatePoints = mutableListOf<Offset>()
            var pos = 0
            while (pos <= bytes.size - 8) {
                val x = buf.getFloat(pos)
                val y = buf.getFloat(pos + 4)
                val validCoord = x.isFinite() && y.isFinite() &&
                    abs(x) in 0.01f..5000f && abs(y) in 0.01f..5000f &&
                    (abs(x) > 1e-3f && abs(y) > 1e-3f)
                if (validCoord) {
                    val prev = candidatePoints.lastOrNull()
                    if (prev == null || hypot(x - prev.x, y - prev.y) in 0.1f..1500f) {
                        candidatePoints.add(Offset(x, y))
                        pos += 8
                        continue
                    }
                }
                if (candidatePoints.size >= 6) {
                    result.add(CadEntity.Polyline(candidatePoints.toMutableList(), isClosed = true, layer = layerName))
                }
                candidatePoints.clear()
                pos += 4
            }
            if (candidatePoints.size >= 6) {
                result.add(CadEntity.Polyline(candidatePoints.toMutableList(), isClosed = true, layer = layerName))
            }
        }
        return result
    }

    fun calculateThreePointArc(p1: Offset, p2: Offset, p3: Offset): CadEntity.Arc? {
        val temp = p2.x * p2.x + p2.y * p2.y
        val bc = (p1.x * p1.x + p1.y * p1.y - temp) / 2.0
        val cd = (temp - p3.x * p3.x - p3.y * p3.y) / 2.0
        val det = (p1.x - p2.x) * (p2.y - p3.y) - (p2.x - p3.x) * (p1.y - p2.y)
        if (abs(det) < 1.0e-5) return null

        val cx = ((bc * (p2.y - p3.y) - cd * (p1.y - p2.y)) / det).toFloat()
        val cy = ((cd * (p1.x - p2.x) - bc * (p2.x - p3.x)) / det).toFloat()
        val center = Offset(cx, cy)
        val radius = (p1 - center).getDistance()

        var a1 = Math.toDegrees(atan2((p1.y - cy).toDouble(), (p1.x - cx).toDouble())).toFloat()
        var a2 = Math.toDegrees(atan2((p2.y - cy).toDouble(), (p2.x - cx).toDouble())).toFloat()
        var a3 = Math.toDegrees(atan2((p3.y - cy).toDouble(), (p3.x - cx).toDouble())).toFloat()
        if (a1 < 0f) a1 += 360f
        if (a2 < 0f) a2 += 360f
        if (a3 < 0f) a3 += 360f

        val sweep13 = if (a3 >= a1) a3 - a1 else (360f - a1 + a3)
        val sweep12 = if (a2 >= a1) a2 - a1 else (360f - a1 + a2)

        return if (sweep12 <= sweep13) {
            CadEntity.Arc(center, radius, a1, a3)
        } else {
            CadEntity.Arc(center, radius, a3, a1)
        }
    }
}

// ============================================================================
// 3. 1:1 SCALE COLORED PDF EXPORTER
// ============================================================================

object CadPdfExporter {
    fun exportToPdf(document: CadDocument, outputStream: OutputStream) {
        val pdfDocument = PdfDocument()
        val entities = document.entities
        if (entities.isEmpty()) {
            val pageInfo = PdfDocument.PageInfo.Builder(200, 200, 1).create()
            val page = pdfDocument.startPage(pageInfo)
            pdfDocument.finishPage(page)
            pdfDocument.writeTo(outputStream)
            pdfDocument.close()
            return
        }

        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE

        for (e in entities) {
            val bb = e.getBoundingBox()
            if (bb.left < minX) minX = bb.left
            if (bb.top < minY) minY = bb.top
            if (bb.right > maxX) maxX = bb.right
            if (bb.bottom > maxY) maxY = bb.bottom
        }

        val paddingMm = 10f
        val paddingCadUnits = paddingMm / document.activeUnits.scaleToMm
        minX -= paddingCadUnits
        minY -= paddingCadUnits
        maxX += paddingCadUnits
        maxY += paddingCadUnits

        val widthCad = (maxX - minX).coerceAtLeast(1f)
        val heightCad = (maxY - minY).coerceAtLeast(1f)

        val ptPerUnit = document.activeUnits.ptPerUnit
        val pageWidthPt = (widthCad * ptPerUnit).roundToInt().coerceAtLeast(72)
        val pageHeightPt = (heightCad * ptPerUnit).roundToInt().coerceAtLeast(72)

        val pageInfo = PdfDocument.PageInfo.Builder(pageWidthPt, pageHeightPt, 1).create()
        val page = pdfDocument.startPage(pageInfo)
        val canvas = page.canvas

        val paint = AndroidPaint().apply {
            isAntiAlias = true
            style = AndroidPaint.Style.STROKE
            strokeWidth = 1.2f
        }

        for (e in entities) {
            paint.color = e.color.toArgb()
            when (e) {
                is CadEntity.Line -> {
                    val x1 = (e.start.x - minX) * ptPerUnit
                    val y1 = pageHeightPt - ((e.start.y - minY) * ptPerUnit)
                    val x2 = (e.end.x - minX) * ptPerUnit
                    val y2 = pageHeightPt - ((e.end.y - minY) * ptPerUnit)
                    canvas.drawLine(x1, y1, x2, y2, paint)
                }
                is CadEntity.Polyline -> {
                    if (e.points.size >= 2) {
                        val path = android.graphics.Path()
                        e.points.forEachIndexed { idx, pt ->
                            val px = (pt.x - minX) * ptPerUnit
                            val py = pageHeightPt - ((pt.y - minY) * ptPerUnit)
                            if (idx == 0) path.moveTo(px, py) else path.lineTo(px, py)
                        }
                        if (e.isClosed) path.close()
                        canvas.drawPath(path, paint)
                    }
                }
                is CadEntity.Arc -> {
                    val cx = (e.center.x - minX) * ptPerUnit
                    val cy = pageHeightPt - ((e.center.y - minY) * ptPerUnit)
                    val r = e.radius * ptPerUnit
                    val oval = android.graphics.RectF(cx - r, cy - r, cx + r, cy + r)
                    val sweep = if (e.endAngleDeg >= e.startAngleDeg) {
                        e.endAngleDeg - e.startAngleDeg
                    } else {
                        360f - e.startAngleDeg + e.endAngleDeg
                    }
                    val pdfStartAngle = 360f - (e.startAngleDeg + sweep)
                    canvas.drawArc(oval, pdfStartAngle, sweep, false, paint)
                }
            }
        }

        pdfDocument.finishPage(page)
        pdfDocument.writeTo(outputStream)
        pdfDocument.close()
    }
}

// ============================================================================
// 4. MAIN ACTIVITY & COMPOSE CAD WORKSPACE
// ============================================================================

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFF38BDF8),
                    surface = Color(0xFF0F172A),
                    background = Color(0xFF020617)
                )
            ) {
                CadScreen()
            }
        }
    }
}

fun queryDisplayName(context: Context, uri: Uri): String {
    var result: String? = null
    if (uri.scheme == "content") {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0) {
                    result = cursor.getString(index)
                }
            }
        }
    }
    return result ?: uri.lastPathSegment?.substringAfterLast('/') ?: "pattern.dxf"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CadScreen() {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var activeDoc by remember { mutableStateOf<CadDocument?>(null) }
    var activeUnitState by remember { mutableStateOf(CadUnit.MM) }
    var showUnitDialog by remember { mutableStateOf(false) }

    var toolMode by remember { mutableStateOf(ToolMode.PAN_ZOOM) }
    var selectedColorPreset by remember { mutableStateOf(Color(0xFF22C55E)) }

    var selectedEntity by remember { mutableStateOf<CadEntity?>(null) }
    var activeControlPointIndex by remember { mutableStateOf(-1) }

    // 线段测长状态：点击第一次显示，再次点击同一段才关闭，点击其他段保留原显示
    val measuredSegments = remember { mutableStateListOf<SegmentMeasureKey>() }

    // 两点测距状态
    var measurePt1 by remember { mutableStateOf<Offset?>(null) }
    var measurePt2 by remember { mutableStateOf<Offset?>(null) }

    // 三点画弧状态（严格 3 点循环，第 4 点重新起算，不会产生多余连线）
    val arcDraftPoints = remember { mutableStateListOf<Offset>() }

    // 画布缩放与平移
    var scale by remember { mutableStateOf(1.5f) }
    var offset by remember { mutableStateOf(Offset(80f, 120f)) }

    // 打开 DXF / Gerber ZIP 文件
    val openCadLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let {
            coroutineScope.launch(Dispatchers.IO) {
                val filename = queryDisplayName(context, uri)
                val lower = filename.lowercase(Locale.ROOT)
                var zipEntries = emptyList<ZipEntryRecord>()
                var entities = emptyList<CadEntity>()
                var unitNote = ""
                var detectedUnit = CadUnit.MM
                val sourceType = if (lower.endsWith(".zip")) "Gerber ZIP" else "DXF"

                context.contentResolver.openInputStream(uri)?.use { stream ->
                    if (lower.endsWith(".zip")) {
                        val parsed = CadParserHelper.parseGerberZipArchive(stream)
                        zipEntries = parsed.first
                        entities = parsed.second
                        unitNote = parsed.third
                    } else {
                        val rawDxf = stream.bufferedReader().use { it.readText() }
                        val insResult = CadParserHelper.detectInsUnits(rawDxf)
                        unitNote = insResult.note
                        detectedUnit = insResult.unit ?: activeUnitState
                        entities = CadParserHelper.parseDxfEntities(rawDxf)
                    }
                }

                withContext(Dispatchers.Main) {
                    val doc = CadDocument(
                        fileName = filename,
                        sourceType = sourceType,
                        originalZipEntries = zipEntries,
                        detectedUnitNote = unitNote,
                        activeUnits = detectedUnit
                    )
                    doc.entities.addAll(entities)
                    activeDoc = doc
                    activeUnitState = detectedUnit
                    selectedEntity = null
                    measuredSegments.clear()
                    measurePt1 = null
                    measurePt2 = null
                    arcDraftPoints.clear()
                    showUnitDialog = true

                    if (entities.isNotEmpty()) {
                        var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE
                        var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
                        for (e in entities) {
                            val bb = e.getBoundingBox()
                            minX = min(minX, bb.left); minY = min(minY, bb.top)
                            maxX = max(maxX, bb.right); maxY = max(maxY, bb.bottom)
                        }
                        offset = Offset(-minX + 60f, -minY + 80f)
                        scale = 1.5f
                    } else {
                        Toast.makeText(context, "已打开文件，但未提取到可绘制图元", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    // 导出 1:1 彩色 PDF（默认沿用原文件名）
    val exportPdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri: Uri? ->
        uri?.let {
            activeDoc?.let { doc ->
                doc.activeUnits = activeUnitState
                coroutineScope.launch(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { os ->
                        CadPdfExporter.exportToPdf(doc, os)
                    }
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, "1:1 PDF 导出完成", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    // 回写导出 Gerber ZIP（不覆盖原文件）
    val saveZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri: Uri? ->
        uri?.let {
            activeDoc?.let { doc ->
                coroutineScope.launch(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { os ->
                        ZipOutputStream(os).use { zos ->
                            doc.originalZipEntries.forEach { entry ->
                                zos.putNextEntry(ZipEntry(entry.name))
                                zos.write(entry.rawBytes)
                                zos.closeEntry()
                            }
                        }
                    }
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, "Gerber ZIP 已安全另存", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = activeDoc?.fileName ?: "DXF / Gerber CAD 看图器",
                            fontSize = 15.sp,
                            maxLines = 1
                        )
                        Text(
                            text = "单位: ${activeUnitState.shortName} | 比例 1:1",
                            fontSize = 11.sp,
                            color = Color.LightGray
                        )
                    }
                },
                actions = {
                    TextButton(onClick = { showUnitDialog = true }) {
                        Text(activeUnitState.shortName.uppercase(Locale.ROOT), color = Color(0xFF38BDF8))
                    }
                    IconButton(onClick = { openCadLauncher.launch(arrayOf("*/*")) }) {
                        Icon(Icons.Default.FolderOpen, contentDescription = "打开 DXF/ZIP")
                    }
                    IconButton(
                        onClick = {
                            val baseName = activeDoc?.fileName?.substringBeforeLast('.') ?: "pattern"
                            exportPdfLauncher.launch("$baseName.pdf")
                        },
                        enabled = activeDoc != null
                    ) {
                        Icon(Icons.Default.PictureAsPdf, contentDescription = "导出 1:1 PDF")
                    }
                    IconButton(
                        onClick = {
                            val baseName = activeDoc?.fileName?.substringBeforeLast('.') ?: "gerber_copy"
                            saveZipLauncher.launch("${baseName}_export.zip")
                        },
                        enabled = activeDoc != null && activeDoc!!.originalZipEntries.isNotEmpty()
                    ) {
                        Icon(Icons.Default.Archive, contentDescription = "另存 ZIP")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        bottomBar = {
            Column(modifier = Modifier.background(MaterialTheme.colorScheme.surface)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("线条颜色:", fontSize = 12.sp, color = Color.Gray)
                    listOf(
                        Color(0xFFEF4444) to "红",
                        Color(0xFFFACC15) to "黄",
                        Color(0xFF22C55E) to "绿"
                    ).forEach { (color, name) ->
                        Button(
                            onClick = {
                                selectedColorPreset = color
                                selectedEntity?.color = color
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (selectedColorPreset == color) color else color.copy(alpha = 0.35f)
                            ),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                            modifier = Modifier.height(28.dp)
                        ) {
                            Text(name, fontSize = 11.sp, color = Color.Black)
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ToolMode.values().forEach { modeItem ->
                        FilterChip(
                            selected = toolMode == modeItem,
                            onClick = {
                                toolMode = modeItem
                                if (modeItem != ToolMode.MEASURE_2P) {
                                    measurePt1 = null
                                    measurePt2 = null
                                }
                                if (modeItem != ToolMode.DRAW_ARC_3P) {
                                    arcDraftPoints.clear()
                                }
                            },
                            label = { Text(modeItem.title, fontSize = 12.sp) }
                        )
                    }
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(Color(0xFF0B0F19))
        ) {
            val transformableState = rememberTransformableState { zoomChange, panChange, _ ->
                if (toolMode == ToolMode.PAN_ZOOM) {
                    scale = (scale * zoomChange).coerceIn(0.05f, 50.0f)
                    offset += panChange
                }
            }

            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .transformable(state = transformableState)
                    .pointerInput(toolMode, activeDoc, scale, offset) {
                        detectTapGestures { screenTouch ->
                            val cadTouch = (screenTouch - offset) / scale
                            val doc = activeDoc ?: return@detectTapGestures
                            val hitTol = 14f / scale

                            when (toolMode) {
                                ToolMode.SELECT -> {
                                    selectedEntity = doc.entities.findLast { it.hitTest(cadTouch, hitTol) }
                                    activeControlPointIndex = -1
                                }
                                ToolMode.MEASURE_SEGMENT -> {
                                    var hitKey: SegmentMeasureKey? = null
                                    for (ent in doc.entities.asReversed()) {
                                        when (ent) {
                                            is CadEntity.Line -> {
                                                if (distancePointToSegment(cadTouch, ent.start, ent.end) <= hitTol) {
                                                    hitKey = SegmentMeasureKey(ent.id, 0)
                                                }
                                            }
                                            is CadEntity.Polyline -> {
                                                val count = if (ent.isClosed) ent.points.size else ent.points.size - 1
                                                for (s in 0 until count) {
                                                    val a = ent.points[s]
                                                    val b = ent.points[(s + 1) % ent.points.size]
                                                    if (distancePointToSegment(cadTouch, a, b) <= hitTol) {
                                                        hitKey = SegmentMeasureKey(ent.id, s)
                                                        break
                                                    }
                                                }
                                            }
                                            else -> {}
                                        }
                                        if (hitKey != null) break
                                    }
                                    if (hitKey != null) {
                                        if (measuredSegments.contains(hitKey)) {
                                            measuredSegments.remove(hitKey)
                                        } else {
                                            measuredSegments.add(hitKey)
                                        }
                                    }
                                }
                                ToolMode.MEASURE_2P -> {
                                    if (measurePt1 == null) {
                                        measurePt1 = cadTouch
                                    } else if (measurePt2 == null) {
                                        measurePt2 = cadTouch
                                    } else {
                                        measurePt1 = cadTouch
                                        measurePt2 = null
                                    }
                                }
                                ToolMode.DRAW_ARC_3P -> {
                                    if (arcDraftPoints.size >= 3) {
                                        arcDraftPoints.clear()
                                    }
                                    arcDraftPoints.add(cadTouch)
                                    if (arcDraftPoints.size == 3) {
                                        val createdArc = CadParserHelper.calculateThreePointArc(
                                            arcDraftPoints[0],
                                            arcDraftPoints[1],
                                            arcDraftPoints[2]
                                        )
                                        if (createdArc != null) {
                                            createdArc.color = selectedColorPreset
                                            doc.entities.add(createdArc)
                                        }
                                        arcDraftPoints.clear()
                                    }
                                }
                                else -> {}
                            }
                        }
                    }
                    .pointerInput(toolMode, activeDoc, scale, offset) {
                        detectDragGestures(
                            onDragStart = { screenTouch ->
                                val cadTouch = (screenTouch - offset) / scale
                                if (toolMode == ToolMode.EDIT_POINTS) {
                                    val ent = selectedEntity ?: activeDoc?.entities?.findLast { it.hitTest(cadTouch, 14f / scale) }?.also {
                                        selectedEntity = it
                                    }
                                    ent?.let { target ->
                                        val pts = target.getControlPoints()
                                        activeControlPointIndex = pts.indexOfFirst { (it - cadTouch).getDistance() <= (18f / scale) }
                                    }
                                }
                            },
                            onDragEnd = {
                                activeControlPointIndex = -1
                            },
                            onDragCancel = {
                                activeControlPointIndex = -1
                            },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                when (toolMode) {
                                    ToolMode.PAN_ZOOM -> {
                                        offset += dragAmount
                                    }
                                    ToolMode.EDIT_POINTS -> {
                                        if (activeControlPointIndex != -1 && selectedEntity != null) {
                                            val cadDelta = dragAmount / scale
                                            val pts = selectedEntity!!.getControlPoints()
                                            if (activeControlPointIndex in pts.indices) {
                                                selectedEntity!!.updateControlPoint(
                                                    activeControlPointIndex,
                                                    pts[activeControlPointIndex] + cadDelta
                                                )
                                            }
                                        }
                                    }
                                    else -> {}
                                }
                            }
                        )
                    }
            ) {
                drawContext.canvas.save()
                drawContext.canvas.translate(offset.x, offset.y)
                drawContext.canvas.scale(scale, scale)

                drawCadGrid(scale, size.width, size.height, offset)

                // 1. 绘制所有 CAD 图元
                activeDoc?.entities?.forEach { entity ->
                    val isSelected = (entity == selectedEntity)
                    val strokeW = if (isSelected) 3.2f / scale else 1.8f / scale
                    val drawColor = if (isSelected) Color(0xFF38BDF8) else entity.color

                    when (entity) {
                        is CadEntity.Line -> {
                            drawLine(
                                color = drawColor,
                                start = entity.start,
                                end = entity.end,
                                strokeWidth = strokeW
                            )
                        }
                        is CadEntity.Polyline -> {
                            if (entity.points.size >= 2) {
                                val path = Path().apply {
                                    moveTo(entity.points[0].x, entity.points[0].y)
                                    for (idx in 1 until entity.points.size) {
                                        lineTo(entity.points[idx].x, entity.points[idx].y)
                                    }
                                    if (entity.isClosed) close()
                                }
                                drawPath(
                                    path = path,
                                    color = drawColor,
                                    style = Stroke(width = strokeW)
                                )
                            }
                        }
                        is CadEntity.Arc -> {
                            val sweep = if (entity.endAngleDeg >= entity.startAngleDeg) {
                                entity.endAngleDeg - entity.startAngleDeg
                            } else {
                                360f - entity.startAngleDeg + entity.endAngleDeg
                            }
                            drawArc(
                                color = drawColor,
                                startAngle = entity.startAngleDeg,
                                sweepAngle = sweep,
                                useCenter = false,
                                topLeft = Offset(entity.center.x - entity.radius, entity.center.y - entity.radius),
                                size = androidx.compose.ui.geometry.Size(entity.radius * 2f, entity.radius * 2f),
                                style = Stroke(width = strokeW)
                            )
                        }
                    }
                }

                // 2. 绘制持久化的多段线测长标注
                activeDoc?.let { doc ->
                    for (key in measuredSegments) {
                        val ent = doc.entities.find { it.id == key.entityId } ?: continue
                        val pair: Pair<Offset, Offset>? = when (ent) {
                            is CadEntity.Line -> Pair(ent.start, ent.end)
                            is CadEntity.Polyline -> {
                                val a = ent.points.getOrNull(key.segmentIndex)
                                val nextIdx = (key.segmentIndex + 1).let { if (ent.isClosed) it % ent.points.size else it }
                                val b = ent.points.getOrNull(nextIdx)
                                if (a != null && b != null) Pair(a, b) else null
                            }
                            else -> null
                        }
                        if (pair != null) {
                            val (pA, pB) = pair
                            drawLine(
                                color = Color(0xFF38BDF8),
                                start = pA,
                                end = pB,
                                strokeWidth = 3.5f / scale
                            )
                            val dist = (pB - pA).getDistance()
                            val label = String.format(Locale.US, "%.2f %s", dist, activeUnitState.shortName)
                            val mid = (pA + pB) / 2f
                            drawCadLabel(mid, label, scale)
                        }
                    }
                }

                // 3. 绘制选中图元的控制点
                if ((toolMode == ToolMode.EDIT_POINTS || toolMode == ToolMode.SELECT) && selectedEntity != null) {
                    selectedEntity!!.getControlPoints().forEachIndexed { idx, pt ->
                        val active = (idx == activeControlPointIndex)
                        drawCircle(
                            color = if (active) Color.White else Color(0xFF38BDF8),
                            radius = (if (active) 7f else 5f) / scale,
                            center = pt
                        )
                        drawCircle(
                            color = Color.Black,
                            radius = 5f / scale,
                            center = pt,
                            style = Stroke(width = 1.5f / scale)
                        )
                    }
                }

                // 4. 绘制三点画弧临时控制点（最多 2 个草稿点，第 3 点即成弧并清空）
                arcDraftPoints.forEachIndexed { idx, pt ->
                    drawCircle(
                        color = if (idx == 0) Color.Red else Color.Yellow,
                        radius = 6f / scale,
                        center = pt
                    )
                }
                if (arcDraftPoints.size == 2) {
                    drawLine(
                        color = Color.Yellow.copy(alpha = 0.6f),
                        start = arcDraftPoints[0],
                        end = arcDraftPoints[1],
                        strokeWidth = 1.5f / scale,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f / scale, 8f / scale))
                    )
                }

                // 5. 绘制两点自由测距
                measurePt1?.let { p1 ->
                    drawCircle(Color(0xFF38BDF8), radius = 6f / scale, center = p1)
                    measurePt2?.let { p2 ->
                        drawCircle(Color(0xFF38BDF8), radius = 6f / scale, center = p2)
                        drawLine(
                            color = Color(0xFF38BDF8),
                            start = p1,
                            end = p2,
                            strokeWidth = 2f / scale,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f / scale, 10f / scale))
                        )
                        val dist = (p2 - p1).getDistance()
                        val dimText = String.format(Locale.US, "%.2f %s", dist, activeUnitState.shortName)
                        drawCadLabel((p1 + p2) / 2f, dimText, scale)
                    }
                }

                drawContext.canvas.restore()
            }

            // 左上角状态提示卡片
            Surface(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(12.dp),
                shape = MaterialTheme.shapes.small,
                color = Color.Black.copy(alpha = 0.75f)
            ) {
                Column(modifier = Modifier.padding(8.dp)) {
                    Text("当前模式: ${toolMode.title}", fontSize = 11.sp, color = Color.White)
                    Text(
                        text = when (toolMode) {
                            ToolMode.MEASURE_SEGMENT -> "点选线段显示长度，再次点选同一段取消"
                            ToolMode.DRAW_ARC_3P -> "依次点击 3 个点生成圆弧 (${arcDraftPoints.size}/3)"
                            ToolMode.MEASURE_2P -> if (measurePt1 == null) "点击起点" else if (measurePt2 == null) "点击终点" else "点击重置"
                            ToolMode.EDIT_POINTS -> if (selectedEntity == null) "请先点选图元再拖动节点" else "拖动蓝色控制点局部修改"
                            else -> "缩放: ${String.format(Locale.US, "%.1f", scale)}x"
                        },
                        fontSize = 11.sp,
                        color = Color(0xFF38BDF8)
                    )
                }
            }
        }
    }

    // 单位识别与手动切换弹窗
    if (showUnitDialog) {
        AlertDialog(
            onDismissRequest = { showUnitDialog = false },
            title = { Text("图纸单位设置") },
            text = {
                Column {
                    val note = activeDoc?.detectedUnitNote ?: ""
                    if (note.isNotEmpty()) {
                        Text(note, fontSize = 13.sp, color = Color(0xFF38BDF8))
                        Spacer(Modifier.height(8.dp))
                    }
                    Text("请选择当前图纸的 1:1 物理单位：", fontSize = 14.sp)
                    Spacer(Modifier.height(8.dp))
                    CadUnit.values().forEach { u ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            RadioButton(
                                selected = (activeUnitState == u),
                                onClick = {
                                    activeUnitState = u
                                    activeDoc?.activeUnits = u
                                }
                            )
                            Text(u.label, fontSize = 14.sp)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showUnitDialog = false }) {
                    Text("确定")
                }
            }
        )
    }
}

// ============================================================================
// 5. CANVAS GRID & TEXT HELPERS
// ============================================================================

fun DrawScope.drawCadLabel(pos: Offset, text: String, scale: Float) {
    drawContext.canvas.nativeCanvas.apply {
        val textPaint = AndroidPaint().apply {
            color = android.graphics.Color.WHITE
            textSize = 30f / scale
            isAntiAlias = true
            isFakeBoldText = true
            setShadowLayer(4f / scale, 0f, 0f, android.graphics.Color.BLACK)
        }
        drawText(text, pos.x + (8f / scale), pos.y - (8f / scale), textPaint)
    }
}

fun DrawScope.drawCadGrid(scale: Float, screenW: Float, screenH: Float, pan: Offset) {
    val step = when {
        scale > 10f -> 1f
        scale > 2f -> 10f
        scale > 0.4f -> 50f
        else -> 200f
    }
    val gridPaint = Color(0xFF1E293B).copy(alpha = 0.6f)

    val leftCad = -pan.x / scale
    val topCad = -pan.y / scale
    val rightCad = leftCad + screenW / scale
    val bottomCad = topCad + screenH / scale

    val startX = floor(leftCad / step) * step
    val endX = ceil(rightCad / step) * step
    val startY = floor(topCad / step) * step
    val endY = ceil(bottomCad / step) * step

    var x = startX
    while (x <= endX) {
        drawLine(gridPaint, Offset(x, topCad), Offset(x, bottomCad), strokeWidth = 0.5f / scale)
        x += step
    }

    var y = startY
    while (y <= endY) {
        drawLine(gridPaint, Offset(leftCad, y), Offset(rightCad, y), strokeWidth = 0.5f / scale)
        y += step
    }

    drawLine(Color(0xFF475569), Offset(0f, topCad), Offset(0f, bottomCad), strokeWidth = 1.2f / scale)
    drawLine(Color(0xFF475569), Offset(leftCad, 0f), Offset(rightCad, 0f), strokeWidth = 1.2f / scale)
}