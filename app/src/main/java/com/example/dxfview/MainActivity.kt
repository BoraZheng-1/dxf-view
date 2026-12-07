package com.example.dxfview

import android.content.Context
import android.graphics.Paint as AndroidPaint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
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
import java.io.OutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

// ==========================================
// 1. DATA STRUCTURES & MODELS
// ==========================================

enum class CadUnit(val label: String, val scaleToMm: Float, val ptPerUnit: Float) {
    MM("Millimeters (mm)", 1.0f, 72f / 25.4f),
    CM("Centimeters (cm)", 10.0f, 72f / 2.54f),
    INCH("Inches (in)", 25.4f, 72f)
}

enum class ToolMode {
    PAN_ZOOM,
    SELECT,
    EDIT_POINTS,
    MEASURE,
    DRAW_ARC_3P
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
            val length = (end - start).getDistance()
            if (length == 0f) return (cadPoint - start).getDistance() <= tolerance
            val t = (((cadPoint.x - start.x) * (end.x - start.x) + (cadPoint.y - start.y) * (end.y - start.y)) / (length * length))
                .coerceIn(0f, 1f)
            val projection = Offset(start.x + t * (end.x - start.x), start.y + t * (end.y - start.y))
            return (cadPoint - projection).getDistance() <= tolerance
        }

        override fun getControlPoints(): List<Offset> = listOf(start, end)

        override fun updateControlPoint(index: Int, newPos: Offset) {
            when (index) {
                0 -> start = newPos
                1 -> end = newPos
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
            center.x - radius, center.y - radius,
            center.x + radius, center.y + radius
        )

        override fun hitTest(cadPoint: Offset, tolerance: Float): Boolean {
            val dist = (cadPoint - center).getDistance()
            if (abs(dist - radius) > tolerance) return false
            var angle = Math.toDegrees(atan2((cadPoint.y - center.y).toDouble(), (cadPoint.x - center.x).toDouble())).toFloat()
            if (angle < 0) angle += 360f
            var s = startAngleDeg % 360f
            var e = endAngleDeg % 360f
            if (s < 0) s += 360f
            if (e < 0) e += 360f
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
                    if (deg < 0) deg += 360f
                    startAngleDeg = deg
                }
                2 -> {
                    radius = (newPos - center).getDistance()
                }
                3 -> {
                    radius = (newPos - center).getDistance()
                    var deg = Math.toDegrees(atan2((newPos.y - center.y).toDouble(), (newPos.x - center.x).toDouble())).toFloat()
                    if (deg < 0) deg += 360f
                    endAngleDeg = deg
                }
            }
        }
    }
}

data class ZipEntryRecord(
    val name: String,
    val rawBytes: ByteArray,
    val lineSeparator: String
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ZipEntryRecord) return false
        return name == other.name && rawBytes.contentEquals(other.rawBytes) && lineSeparator == other.lineSeparator
    }
    override fun hashCode(): Int {
        var result = name.hashCode()
        result = 31 * result + rawBytes.contentHashCode()
        result = 31 * result + lineSeparator.hashCode()
        return result
    }
}

data class CadDocument(
    val fileName: String,
    val originalZipEntries: List<ZipEntryRecord> = emptyList(),
    val rawDxfContent: String = "",
    val detectedUnits: CadUnit = CadUnit.MM,
    var activeUnits: CadUnit = CadUnit.MM,
    val entities: MutableList<CadEntity> = mutableStateListOf()
)

// ==========================================
// 2. PARSERS (DXF & GERBER ARCHIVE)
// ==========================================

object CadParserHelper {

    fun detectLineSeparator(text: String): String {
        return when {
            text.contains("\r\n") -> "\r\n"
            text.contains("\r") -> "\r"
            else -> "\n"
        }
    }

    fun parseInsUnits(dxfText: String): CadUnit {
        val lines = dxfText.lines()
        for (i in 0 until lines.size - 2) {
            if (lines[i].trim() == "\$INSUNITS") {
                if (lines[i + 1].trim() == "70") {
                    return when (lines[i + 2].trim().toIntOrNull()) {
                        1 -> CadUnit.INCH
                        4 -> CadUnit.MM
                        5 -> CadUnit.CM
                        else -> CadUnit.MM
                    }
                }
            }
        }
        return CadUnit.MM
    }

    fun parseDxfEntities(dxfText: String): List<CadEntity> {
        val result = mutableListOf<CadEntity>()
        val lines = dxfText.lines().map { it.trim() }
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

    fun parseZipArchive(stream: java.io.InputStream): Pair<List<ZipEntryRecord>, String?> {
        val records = mutableListOf<ZipEntryRecord>()
        var primaryDxfText: String? = null
        val zis = ZipInputStream(stream)
        var entry: ZipEntry? = zis.nextEntry

        while (entry != null) {
            if (!entry.isDirectory) {
                val bytes = zis.readBytes()
                val textSample = String(bytes.take(2048).toByteArray(), Charsets.ISO_8859_1)
                val lineSep = detectLineSeparator(textSample)
                val record = ZipEntryRecord(entry.name, bytes, lineSep)
                records.add(record)

                val lowerName = entry.name.lowercase()
                if (lowerName.endsWith(".dxf") || lowerName.endsWith(".tmp") || lowerName.endsWith(".asc") || lowerName.endsWith(".out")) {
                    if (primaryDxfText == null) {
                        val fullContent = String(bytes, Charsets.UTF_8)
                        if (fullContent.contains("HEADER") || fullContent.contains("ENTITIES")) {
                            primaryDxfText = fullContent
                        }
                    }
                }
            }
            zis.closeEntry()
            entry = zis.nextEntry
        }
        return Pair(records, primaryDxfText)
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
        if (a1 < 0) a1 += 360f
        if (a2 < 0) a2 += 360f
        if (a3 < 0) a3 += 360f

        val sweep13 = if (a3 >= a1) a3 - a1 else (360f - a1 + a3)
        val sweep12 = if (a2 >= a1) a2 - a1 else (360f - a1 + a2)

        return if (sweep12 <= sweep13) {
            CadEntity.Arc(center, radius, a1, a3)
        } else {
            CadEntity.Arc(center, radius, a3, a1)
        }
    }
}

// ==========================================
// 3. 1:1 SCALE COLORED PDF EXPORTER
// ==========================================

object CadPdfExporter {
    fun exportToPdf(
        context: Context,
        document: CadDocument,
        outputStream: OutputStream
    ) {
        val pdfDocument = PdfDocument()
        val entities = document.entities
        if (entities.isEmpty()) {
            val pageInfo = PdfDocument.PageInfo.Builder(100, 100, 1).create()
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

        val widthCad = maxX - minX
        val heightCad = maxY - minY

        val ptPerUnit = document.activeUnits.ptPerUnit
        val pageWidthPt = (widthCad * ptPerUnit).roundToInt().coerceAtLeast(72)
        val pageHeightPt = (heightCad * ptPerUnit).roundToInt().coerceAtLeast(72)

        val pageInfo = PdfDocument.PageInfo.Builder(pageWidthPt, pageHeightPt, 1).create()
        val page = pdfDocument.startPage(pageInfo)
        val canvas = page.canvas

        val paint = AndroidPaint().apply {
            isAntiAlias = true
            style = AndroidPaint.Style.STROKE
            strokeWidth = 1.0f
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

// ==========================================
// 4. MAIN ACTIVITY & COMPOSE CAD WORKSPACE
// ==========================================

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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CadScreen() {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var activeDoc by remember { mutableStateOf<CadDocument?>(null) }
    var showUnitDialog by remember { mutableStateOf(false) }
    var pendingDetectedUnits by remember { mutableStateOf(CadUnit.MM) }

    var toolMode by remember { mutableStateOf(ToolMode.PAN_ZOOM) }
    var selectedColorPreset by remember { mutableStateOf(Color(0xFF22C55E)) }

    var selectedEntity by remember { mutableStateOf<CadEntity?>(null) }
    var activeControlPointIndex by remember { mutableStateOf(-1) }

    var measurePt1 by remember { mutableStateOf<Offset?>(null) }
    var measurePt2 by remember { mutableStateOf<Offset?>(null) }

    var arcPt1 by remember { mutableStateOf<Offset?>(null) }
    var arcPt2 by remember { mutableStateOf<Offset?>(null) }

    var scale by remember { mutableStateOf(1.0f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    val openCadLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let {
            coroutineScope.launch(Dispatchers.IO) {
                val filename = uri.lastPathSegment?.substringAfterLast('/') ?: "imported_pattern.dxf"
                val lower = filename.lowercase()
                var rawDxf = ""
                var zipEntries = emptyList<ZipEntryRecord>()

                context.contentResolver.openInputStream(uri)?.use { stream ->
                    if (lower.endsWith(".zip")) {
                        val parsed = CadParserHelper.parseZipArchive(stream)
                        zipEntries = parsed.first
                        rawDxf = parsed.second ?: ""
                    } else {
                        rawDxf = stream.bufferedReader().use { it.readText() }
                    }
                }

                val detected = CadParserHelper.parseInsUnits(rawDxf)
                val entities = CadParserHelper.parseDxfEntities(rawDxf)

                withContext(Dispatchers.Main) {
                    val doc = CadDocument(
                        fileName = filename,
                        originalZipEntries = zipEntries,
                        rawDxfContent = rawDxf,
                        detectedUnits = detected,
                        activeUnits = detected
                    )
                    doc.entities.addAll(entities)
                    activeDoc = doc
                    pendingDetectedUnits = detected
                    showUnitDialog = true

                    if (entities.isNotEmpty()) {
                        var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE
                        var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
                        for (e in entities) {
                            val bb = e.getBoundingBox()
                            minX = min(minX, bb.left); minY = min(minY, bb.top)
                            maxX = max(maxX, bb.right); maxY = max(maxY, bb.bottom)
                        }
                        offset = Offset(-minX + 50f, -minY + 50f)
                        scale = 1.5f
                    }
                }
            }
        }
    }

    val exportPdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri: Uri? ->
        uri?.let {
            activeDoc?.let { doc ->
                coroutineScope.launch(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { os ->
                        CadPdfExporter.exportToPdf(context, doc, os)
                    }
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, "1:1 PDF Export Completed", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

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
                        Toast.makeText(context, "Preserved Archive Exported Safely", Toast.LENGTH_SHORT).show()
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
                            text = activeDoc?.fileName ?: "Apparel DXF/CAD Studio",
                            fontSize = 15.sp,
                            maxLines = 1
                        )
                        Text(
                            text = "Unit: ${activeDoc?.activeUnits?.name ?: "None"} | Scale 1:1",
                            fontSize = 11.sp,
                            color = Color.LightGray
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { openCadLauncher.launch(arrayOf("*/*")) }) {
                        Icon(Icons.Default.Add, contentDescription = "Open DXF/ZIP")
                    }
                    IconButton(
                        onClick = {
                            val baseName = activeDoc?.fileName?.substringBeforeLast('.') ?: "pattern"
                            exportPdfLauncher.launch("${baseName}_1to1_export.pdf")
                        },
                        enabled = activeDoc != null
                    ) {
                        Icon(Icons.Default.Share, contentDescription = "Export PDF")
                    }
                    IconButton(
                        onClick = {
                            val baseName = activeDoc?.fileName?.substringBeforeLast('.') ?: "garment"
                            saveZipLauncher.launch("${baseName}_roundtrip.zip")
                        },
                        enabled = activeDoc != null && activeDoc!!.originalZipEntries.isNotEmpty()
                    ) {
                        Icon(Icons.Default.Done, contentDescription = "Roundtrip ZIP")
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
                    Text("Layer Color:", fontSize = 12.sp, color = Color.Gray)
                    listOf(
                        Color(0xFFEF4444) to "Red",
                        Color(0xFFFACC15) to "Yellow",
                        Color(0xFF22C55E) to "Green"
                    ).forEach { (color, name) ->
                        Button(
                            onClick = {
                                selectedColorPreset = color
                                selectedEntity?.color = color
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (selectedColorPreset == color) color else color.copy(alpha = 0.35f)
                            ),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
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
                    FilterChip(
                        selected = toolMode == ToolMode.PAN_ZOOM,
                        onClick = { toolMode = ToolMode.PAN_ZOOM },
                        label = { Text("Pan & Zoom") },
                        leadingIcon = { Icon(Icons.Default.Search, null, modifier = Modifier.size(16.dp)) }
                    )
                    FilterChip(
                        selected = toolMode == ToolMode.SELECT,
                        onClick = { toolMode = ToolMode.SELECT },
                        label = { Text("Select") },
                        leadingIcon = { Icon(Icons.Default.Check, null, modifier = Modifier.size(16.dp)) }
                    )
                    FilterChip(
                        selected = toolMode == ToolMode.EDIT_POINTS,
                        onClick = { toolMode = ToolMode.EDIT_POINTS },
                        label = { Text("Control Points") },
                        leadingIcon = { Icon(Icons.Default.Edit, null, modifier = Modifier.size(16.dp)) }
                    )
                    FilterChip(
                        selected = toolMode == ToolMode.MEASURE,
                        onClick = {
                            toolMode = ToolMode.MEASURE
                            measurePt1 = null
                            measurePt2 = null
                        },
                        label = { Text("Measure") },
                        leadingIcon = { Icon(Icons.Default.Info, null, modifier = Modifier.size(16.dp)) }
                    )
                    FilterChip(
                        selected = toolMode == ToolMode.DRAW_ARC_3P,
                        onClick = {
                            toolMode = ToolMode.DRAW_ARC_3P
                            arcPt1 = null
                            arcPt2 = null
                        },
                        label = { Text("3-Pt Arc") },
                        leadingIcon = { Icon(Icons.Default.Create, null, modifier = Modifier.size(16.dp)) }
                    )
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
                        detectDragGestures(
                            onDragStart = { screenTouch ->
                                val cadTouch = (screenTouch - offset) / scale
                                when (toolMode) {
                                    ToolMode.PAN_ZOOM -> { }
                                    ToolMode.SELECT -> {
                                        selectedEntity = activeDoc?.entities?.findLast {
                                            it.hitTest(cadTouch, 12f / scale)
                                        }
                                        activeControlPointIndex = -1
                                    }
                                    ToolMode.EDIT_POINTS -> {
                                        selectedEntity?.let { ent ->
                                            val pts = ent.getControlPoints()
                                            val hitIdx = pts.indexOfFirst { (it - cadTouch).getDistance() <= (16f / scale) }
                                            activeControlPointIndex = hitIdx
                                        }
                                    }
                                    ToolMode.MEASURE -> {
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
                                        if (arcPt1 == null) {
                                            arcPt1 = cadTouch
                                        } else if (arcPt2 == null) {
                                            arcPt2 = cadTouch
                                        } else {
                                            val p3 = cadTouch
                                            val createdArc = CadParserHelper.calculateThreePointArc(arcPt1!!, arcPt2!!, p3)
                                            if (createdArc != null) {
                                                createdArc.color = selectedColorPreset
                                                activeDoc?.entities?.add(createdArc)
                                            }
                                            arcPt1 = null
                                            arcPt2 = null
                                        }
                                    }
                                }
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
                                            val currentPts = selectedEntity!!.getControlPoints()
                                            if (activeControlPointIndex < currentPts.size) {
                                                val newPos = currentPts[activeControlPointIndex] + cadDelta
                                                selectedEntity!!.updateControlPoint(activeControlPointIndex, newPos)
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

                activeDoc?.entities?.forEach { entity ->
                    val isSelected = (entity == selectedEntity)
                    val strokeW = if (isSelected) 3.5f / scale else 1.8f / scale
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

                if ((toolMode == ToolMode.EDIT_POINTS || toolMode == ToolMode.SELECT) && selectedEntity != null) {
                    val controlPoints = selectedEntity!!.getControlPoints()
                    controlPoints.forEachIndexed { idx, pt ->
                        val isHandleActive = (idx == activeControlPointIndex)
                        drawCircle(
                            color = if (isHandleActive) Color.White else Color(0xFF38BDF8),
                            radius = (if (isHandleActive) 7f else 5f) / scale,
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

                arcPt1?.let { p1 ->
                    drawCircle(Color.Red, radius = 6f / scale, center = p1)
                }
                arcPt2?.let { p2 ->
                    drawCircle(Color.Yellow, radius = 6f / scale, center = p2)
                }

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

                        val distInUnits = (p2 - p1).getDistance()
                        val unitLabel = activeDoc?.activeUnits?.name?.lowercase() ?: "units"
                        val dimText = String.format("%.2f %s", distInUnits, unitLabel)

                        val mid = (p1 + p2) / 2f
                        drawContext.canvas.nativeCanvas.apply {
                            val textPaint = AndroidPaint().apply {
                                color = android.graphics.Color.WHITE
                                textSize = 32f / scale
                                isAntiAlias = true
                                setShadowLayer(4f / scale, 0f, 0f, android.graphics.Color.BLACK)
                            }
                            drawText(dimText, mid.x + (10f / scale), mid.y - (10f / scale), textPaint)
                        }
                    }
                }

                drawContext.canvas.restore()
            }

            Surface(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(12.dp),
                shape = MaterialTheme.shapes.small,
                color = Color.Black.copy(alpha = 0.75f)
            ) {
                Column(modifier = Modifier.padding(8.dp)) {
                    Text("Tool: ${toolMode.name}", fontSize = 11.sp, color = Color.White)
                    Text(
                        text = when (toolMode) {
                            ToolMode.DRAW_ARC_3P -> if (arcPt1 == null) "Click Point 1" else if (arcPt2 == null) "Click Point 2" else "Click Point 3"
                            ToolMode.MEASURE -> if (measurePt1 == null) "Click Start" else if (measurePt2 == null) "Click End" else "Done"
                            ToolMode.EDIT_POINTS -> if (selectedEntity == null) "Select Entity First" else "Drag highlighted node"
                            else -> "Zoom: ${String.format("%.1f", scale)}x"
                        },
                        fontSize = 11.sp,
                        color = Color(0xFF38BDF8)
                    )
                }
            }
        }
    }

    if (showUnitDialog && activeDoc != null) {
        AlertDialog(
            onDismissRequest = { showUnitDialog = false },
            title = { Text("Drawing Units Detected") },
            text = {
                Column {
                    Text("Header \$INSUNITS: ${pendingDetectedUnits.label}\nSelect target units for 1:1 scaling:")
                    Spacer(Modifier.height(8.dp))
                    CadUnit.values().forEach { u ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            RadioButton(
                                selected = (activeDoc!!.activeUnits == u),
                                onClick = { activeDoc!!.activeUnits = u }
                            )
                            Text(u.label, fontSize = 14.sp)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showUnitDialog = false }) {
                    Text("Apply")
                }
            }
        )
    }
}

// ==========================================
// 5. DRAW SCOPE UTILITIES
// ==========================================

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
