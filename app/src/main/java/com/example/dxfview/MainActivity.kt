package com.example.dxfview

import android.content.Intent
import android.graphics.Paint
import android.net.Uri
import android.os.Bundle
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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import java.io.ByteArrayOutputStream
import java.io.InputStream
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

sealed class DxfEntity {
    abstract val id: Int
    abstract val layer: String

    data class LineEntity(
        override val id: Int,
        override val layer: String,
        val start: Pt2D,
        val end: Pt2D
    ) : DxfEntity()

    data class PolylineEntity(
        override val id: Int,
        override val layer: String,
        val points: List<Pt2D>,
        val closed: Boolean
    ) : DxfEntity()

    data class CircleEntity(
        override val id: Int,
        override val layer: String,
        val center: Pt2D,
        val radius: Float
    ) : DxfEntity()

    data class ArcEntity(
        override val id: Int,
        override val layer: String,
        val center: Pt2D,
        val radius: Float,
        val startAngleDeg: Float,
        val endAngleDeg: Float
    ) : DxfEntity()

    data class TextEntity(
        override val id: Int,
        override val layer: String,
        val position: Pt2D,
        val text: String,
        val height: Float,
        val rotationDeg: Float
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
    MEASURE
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
        val utf8 = String(bytes, Charsets.UTF_8)
        if (utf8.contains("ENTITIES") || utf8.contains("SECTION")) {
            return utf8
        }
        return try {
            String(bytes, Charset.forName("GB18030"))
        } catch (_: Exception) {
            utf8
        }
    }

    private fun cleanMText(raw: String): String {
        return raw
            .replace("\\P", "\n")
            .replace("\\p", "\n")
            .replace(Regex("\\\\[FfHhCcQqWwAaTt][^;]*;"), "")
            .replace("{", "")
            .replace("}", "")
            .trim()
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

            when (type) {
                "LINE" -> {
                    val p1 = Pt2D(floatVal(10), floatVal(20))
                    val p2 = Pt2D(floatVal(11), floatVal(21))
                    targetList.add(DxfEntity.LineEntity(nextId++, layer, p1, p2))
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
                        targetList.add(DxfEntity.PolylineEntity(nextId++, layer, pts, closed))
                    }
                }
                "POLYLINE" -> {
                    val closed = (intVal(70, 0) and 1) == 1
                    targetList.add(DxfEntity.PolylineEntity(nextId++, layer, mutableListOf(), closed))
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
                            DxfEntity.CircleEntity(nextId++, layer, Pt2D(floatVal(10), floatVal(20)), r)
                        )
                    }
                }
                "ARC" -> {
                    val r = floatVal(40)
                    if (r > 0f) {
                        targetList.add(
                            DxfEntity.ArcEntity(
                                nextId++,
                                layer,
                                Pt2D(floatVal(10), floatVal(20)),
                                r,
                                floatVal(50),
                                floatVal(51)
                            )
                        )
                    }
                }
                "TEXT" -> {
                    val content = strVal(1, "").trim()
                    if (content.isNotEmpty()) {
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
                                text = content,
                                height = h,
                                rotationDeg = floatVal(50, 0f)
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
                    val cleaned = cleanMText(sb.toString())
                    if (cleaned.isNotEmpty()) {
                        val h = max(floatVal(40, 12f), 2f)
                        val rotRad = floatVal(50, 0f)
                        val rotDeg = if (abs(floatVal(11, 0f)) > 1e-4f || abs(floatVal(21, 0f)) > 1e-4f) {
                            (atan2(floatVal(21), floatVal(11)) * 180.0 / PI).toFloat()
                        } else {
                            rotRad
                        }
                        targetList.add(
                            DxfEntity.TextEntity(
                                id = nextId++,
                                layer = layer,
                                position = Pt2D(floatVal(10), floatVal(20)),
                                text = cleaned,
                                height = h,
                                rotationDeg = rotDeg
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
                        targetList.add(DxfEntity.PolylineEntity(nextId++, layer, pts, isFull))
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
                        targetList.add(DxfEntity.PolylineEntity(nextId++, layer, ctrlPts, closed))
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
                        when (bEnt) {
                            is DxfEntity.LineEntity -> {
                                targetList.add(
                                    DxfEntity.LineEntity(nextId++, mappedLayer, xform(bEnt.start), xform(bEnt.end))
                                )
                            }
                            is DxfEntity.PolylineEntity -> {
                                targetList.add(
                                    DxfEntity.PolylineEntity(
                                        nextId++,
                                        mappedLayer,
                                        bEnt.points.map(::xform),
                                        bEnt.closed
                                    )
                                )
                            }
                            is DxfEntity.CircleEntity -> {
                                targetList.add(
                                    DxfEntity.CircleEntity(nextId++, mappedLayer, xform(bEnt.center), bEnt.radius * abs(sx))
                                )
                            }
                            is DxfEntity.ArcEntity -> {
                                targetList.add(
                                    DxfEntity.ArcEntity(
                                        nextId++,
                                        mappedLayer,
                                        xform(bEnt.center),
                                        bEnt.radius * abs(sx),
                                        bEnt.startAngleDeg + rotDeg,
                                        bEnt.endAngleDeg + rotDeg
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
                                        rotationDeg = bEnt.rotationDeg + rotDeg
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

        entities.forEach { ent ->
            when (ent) {
                is DxfEntity.LineEntity -> {
                    includePt(ent.start)
                    includePt(ent.end)
                }
                is DxfEntity.PolylineEntity -> ent.points.forEach(::includePt)
                is DxfEntity.CircleEntity -> {
                    includePt(Pt2D(ent.center.x - ent.radius, ent.center.y - ent.radius))
                    includePt(Pt2D(ent.center.x + ent.radius, ent.center.y + ent.radius))
                }
                is DxfEntity.ArcEntity -> {
                    includePt(Pt2D(ent.center.x - ent.radius, ent.center.y - ent.radius))
                    includePt(Pt2D(ent.center.x + ent.radius, ent.center.y + ent.radius))
                }
                is DxfEntity.TextEntity -> {
                    includePt(ent.position)
                }
            }
        }

        if (!minX.isFinite()) {
            minX = 0f; minY = 0f; maxX = 100f; maxY = 100f
        }

        return DxfModel(entities, minX, minY, maxX, maxY, isBinaryDxf = false)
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

private fun formatEntityDetail(entity: DxfEntity): String = when (entity) {
    is DxfEntity.LineEntity -> {
        val len = hypot(entity.end.x - entity.start.x, entity.end.y - entity.start.y)
        String.format(Locale.US, "LINE | 图层: %s | 长度: %.2f", entity.layer, len)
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
        String.format(Locale.US, "CIRCLE | 图层: %s | 半径: %.2f", entity.layer, entity.radius)
    }
    is DxfEntity.ArcEntity -> {
        String.format(
            Locale.US,
            "ARC | 图层: %s | 半径: %.2f | %.1f°~%.1f°",
            entity.layer,
            entity.radius,
            entity.startAngleDeg,
            entity.endAngleDeg
        )
    }
    is DxfEntity.TextEntity -> {
        "TEXT | 图层: ${entity.layer} | 内容: ${entity.text.replace("\n", " ")}"
    }
}

@Composable
fun CadCanvasView(
    model: DxfModel?,
    selectedId: Int,
    onSelectEntity: (Int) -> Unit,
    showTexts: Boolean,
    activeTool: CanvasTool,
    measureStart: Pt2D?,
    measureEnd: Pt2D?,
    onMeasurePoint: (Pt2D) -> Unit,
    fitTrigger: Int,
    modifier: Modifier = Modifier
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var canvasSize by remember { mutableStateOf(Size.Zero) }

    val textPaint = remember {
        Paint().apply {
            isAntiAlias = true
            color = android.graphics.Color.parseColor("#FDE68A")
        }
    }

    fun fitToScreen(m: DxfModel, size: Size) {
        if (size.width <= 0f || size.height <= 0f) return
        val spanX = max(m.maxX - m.minX, 1e-3f)
        val spanY = max(m.maxY - m.minY, 1e-3f)
        val targetScale = min(size.width / spanX, size.height / spanY) * 0.85f
        val cx = (m.minX + m.maxX) * 0.5f
        val cy = (m.minY + m.maxY) * 0.5f
        scale = targetScale
        pan = Offset(
            x = size.width * 0.5f - cx * targetScale,
            y = size.height * 0.5f + cy * targetScale
        )
    }

    LaunchedEffect(model, fitTrigger, canvasSize) {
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
            .pointerInput(Unit) {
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
            .pointerInput(model, scale, pan, activeTool, showTexts) {
                detectTapGestures { tapPos ->
                    val currentModel = model ?: return@detectTapGestures
                    val worldTap = screenToWorld(tapPos)

                    if (activeTool == CanvasTool.MEASURE) {
                        onMeasurePoint(worldTap)
                        return@detectTapGestures
                    }

                    val hitToleranceWorld = 28f / max(scale, 1e-4f)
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
            if (canvasSize != size) {
                canvasSize = size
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
            val normalEntities = currentModel.entities.filter { it.id != selectedId }
            val selectedEntities = currentModel.entities.filter { it.id == selectedId }

            fun renderEntity(ent: DxfEntity, isSelected: Boolean) {
                val strokeColor = if (isSelected) Color(0xFFFACC15) else Color(0xFF38BDF8)
                val strokeWidth = if (isSelected) 5.5f else 2.2f

                when (ent) {
                    is DxfEntity.LineEntity -> {
                        val p1 = worldToScreen(ent.start)
                        val p2 = worldToScreen(ent.end)
                        drawLine(
                            color = strokeColor,
                            start = p1,
                            end = p2,
                            strokeWidth = strokeWidth,
                            cap = StrokeCap.Round
                        )
                        if (isSelected) {
                            drawCircle(color = Color(0xFFFB923C), radius = 7f, center = p1)
                            drawCircle(color = Color(0xFFFB923C), radius = 7f, center = p2)
                        }
                    }
                    is DxfEntity.PolylineEntity -> {
                        if (ent.points.size >= 2) {
                            val path = Path()
                            val firstPt = worldToScreen(ent.points.first())
                            path.moveTo(firstPt.x, firstPt.y)
                            for (i in 1 until ent.points.size) {
                                val pt = worldToScreen(ent.points[i])
                                path.lineTo(pt.x, pt.y)
                            }
                            if (ent.closed) {
                                path.close()
                            }
                            drawPath(
                                path = path,
                                color = strokeColor,
                                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                            )
                            if (isSelected) {
                                ent.points.forEach { pt ->
                                    drawCircle(
                                        color = Color(0xFFFB923C),
                                        radius = 6f,
                                        center = worldToScreen(pt)
                                    )
                                }
                            }
                        }
                    }
                    is DxfEntity.CircleEntity -> {
                        val c = worldToScreen(ent.center)
                        val rPx = max(ent.radius * scale, 1.5f)
                        drawCircle(
                            color = strokeColor,
                            radius = rPx,
                            center = c,
                            style = Stroke(width = strokeWidth)
                        )
                        if (isSelected) {
                            drawCircle(color = Color(0xFFFB923C), radius = 6f, center = c)
                        }
                    }
                    is DxfEntity.ArcEntity -> {
                        val c = worldToScreen(ent.center)
                        val rPx = max(ent.radius * scale, 1.5f)
                        val topLeft = Offset(c.x - rPx, c.y - rPx)
                        val sweep = (ent.endAngleDeg - ent.startAngleDeg).let { diff ->
                            val norm = diff % 360f
                            if (norm <= 0f) norm + 360f else norm
                        }
                        drawArc(
                            color = strokeColor,
                            startAngle = -ent.endAngleDeg,
                            sweepAngle = sweep,
                            useCenter = false,
                            topLeft = topLeft,
                            size = Size(rPx * 2f, rPx * 2f),
                            style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                        )
                    }
                    is DxfEntity.TextEntity -> {
                        if (!showTexts) return
                        val posPx = worldToScreen(ent.position)
                        val fontPx = (ent.height * scale).coerceIn(22f, 64f)
                        textPaint.textSize = fontPx
                        textPaint.color = if (isSelected) {
                            android.graphics.Color.parseColor("#FACC15")
                        } else {
                            android.graphics.Color.parseColor("#FDE68A")
                        }
                        val canvas = drawContext.canvas.nativeCanvas
                        val linesOfText = ent.text.split("\n")
                        linesOfText.forEachIndexed { idx, line ->
                            canvas.drawText(
                                line,
                                posPx.x,
                                posPx.y + idx * fontPx * 1.2f,
                                textPaint
                            )
                        }
                    }
                }
            }

            normalEntities.forEach { renderEntity(it, isSelected = false) }
            selectedEntities.forEach { renderEntity(it, isSelected = true) }

            if (measureStart != null) {
                val p1 = worldToScreen(measureStart)
                drawCircle(color = Color(0xFF34D399), radius = 8f, center = p1)
                if (measureEnd != null) {
                    val p2 = worldToScreen(measureEnd)
                    drawLine(
                        color = Color(0xFF34D399),
                        start = p1,
                        end = p2,
                        strokeWidth = 3.5f,
                        cap = StrokeCap.Round
                    )
                    drawCircle(color = Color(0xFF34D399), radius = 8f, center = p2)
                }
            }
        }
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
                    var selectedId by remember { mutableIntStateOf(-1) }
                    var fitTrigger by remember { mutableIntStateOf(0) }
                    var statusText by remember { mutableStateOf("请选择 DXF 文件") }
                    var showTexts by remember { mutableStateOf(true) }
                    var activeTool by remember { mutableStateOf(CanvasTool.SELECT) }
                    var measureStart by remember { mutableStateOf<Pt2D?>(null) }
                    var measureEnd by remember { mutableStateOf<Pt2D?>(null) }

                    fun loadDxfUri(uri: Uri) {
                        try {
                            contentResolver.openInputStream(uri)?.use { stream ->
                                val parsed = DxfParser.parse(stream)
                                model = parsed
                                selectedId = -1
                                measureStart = null
                                measureEnd = null
                                fitTrigger++
                                val textCount = parsed.entities.count { it is DxfEntity.TextEntity }
                                statusText = when {
                                    parsed.isBinaryDxf -> "二进制 DXF 暂不支持"
                                    parsed.entities.isEmpty() -> "未解析出图元 (0 个)"
                                    else -> "图元: ${parsed.entities.size} (文字: $textCount)"
                                }
                            } ?: run {
                                statusText = "无法读取该文件"
                            }
                        } catch (e: Exception) {
                            statusText = "打开失败: ${e.message ?: "读取异常"}"
                        }
                    }

                    LaunchedEffect(incomingUri) {
                        if (incomingUri != null) {
                            loadDxfUri(incomingUri)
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
                            loadDxfUri(uri)
                        }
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
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Button(onClick = { picker.launch(arrayOf("*/*")) }) {
                                Text("打开 DXF")
                            }
                            Text(
                                text = statusText,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 8.dp)
                            )
                            Button(onClick = {
                                if (model != null) {
                                    fitTrigger++
                                }
                            }) {
                                Text("居中")
                            }
                        }

                        if (selectedEntity != null && activeTool == CanvasTool.SELECT) {
                            Text(
                                text = formatEntityDetail(selectedEntity),
                                color = Color(0xFFFACC15),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(Color(0xFF172033))
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }

                        CadCanvasView(
                            model = model,
                            selectedId = selectedId,
                            onSelectEntity = { id ->
                                selectedId = id
                                val hit = model?.entities?.firstOrNull { it.id == id }
                                statusText = if (hit != null) {
                                    "已选中 #${hit.id} (图层 ${hit.layer})"
                                } else {
                                    val textCount = model?.entities?.count { it is DxfEntity.TextEntity } ?: 0
                                    "图元: ${model?.entities?.size ?: 0} (文字: $textCount)"
                                }
                            },
                            showTexts = showTexts,
                            activeTool = activeTool,
                            measureStart = measureStart,
                            measureEnd = measureEnd,
                            onMeasurePoint = { pt ->
                                if (measureStart == null || measureEnd != null) {
                                    measureStart = pt
                                    measureEnd = null
                                    statusText = "测距起点已定，请点第二点"
                                } else {
                                    measureEnd = pt
                                    val dist = hypot(pt.x - measureStart!!.x, pt.y - measureStart!!.y)
                                    statusText = String.format(Locale.US, "两点距离: %.2f", dist)
                                }
                            },
                            fitTrigger = fitTrigger,
                            modifier = Modifier.weight(1f)
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color(0xFF1E293B))
                                .navigationBarsPadding()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Button(
                                onClick = { showTexts = !showTexts },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (showTexts) Color(0xFF2563EB) else Color(0xFF334155)
                                )
                            ) {
                                Text(if (showTexts) "文字: 开" else "文字: 关")
                            }

                            Button(
                                onClick = {
                                    if (activeTool == CanvasTool.MEASURE) {
                                        activeTool = CanvasTool.SELECT
                                        measureStart = null
                                        measureEnd = null
                                        statusText = "已切回选择模式"
                                    } else {
                                        activeTool = CanvasTool.MEASURE
                                        measureStart = null
                                        measureEnd = null
                                        statusText = "测距模式：依次点击两点"
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (activeTool == CanvasTool.MEASURE) Color(0xFF059669) else Color(0xFF334155)
                                )
                            ) {
                                Text(if (activeTool == CanvasTool.MEASURE) "退出测距" else "两点测距")
                            }

                            Button(
                                onClick = {
                                    selectedId = -1
                                    measureStart = null
                                    measureEnd = null
                                    fitTrigger++
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFF334155)
                                )
                            ) {
                                Text("重置")
                            }
                        }
                    }
                }
            }
        }
    }
}
