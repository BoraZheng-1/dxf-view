// [FIX ROUND 4] 本轮（单位/原纸版信息/布纹线/对称/跳码）：
// 1) 单位：DXF 导入一律按 mm 解析（弹窗默认 mm、文件头检测仅提示），打开后界面统一以 cm 显示，
//    坐标按 chosenUnit.mmFactor/CM.mmFactor 换算，物理尺寸不变；放码档差输入单位跟随 currentUnit。
// 2) 导入弹窗移除“缝份交换（转换/不转换）”选项，导入时不转换、保留原纸版轮廓/缝份角色。
// 3) 原纸版信息：解析阶段从块的 Quantity 文字固化“裁片名→数量”，裁片信息默认读取。
//    布纹线：改用原纸版真正的布纹线——图层 5/7 的固定短垂直线（层5/6/7/8几何已核对：
//    层1净样轮廓、层14缝份、层5/7布纹线、层6领子水平对称线、层8前后片垂直对称线+标注）。
//    层5/7不受最小长度限制（领子布纹仅9mm）；识别时排除对称线；水平/垂直/手动模式按质心即时生成，调整即生效。
// 4) 对称补全：按原纸版“对称线(M线)”客观判定需对称的半片，不再靠名称猜“领”。
//    - 前后片：层8 贯穿高度的垂直中线 → 绕该线左右镜像；
//    - 领子：层6 横跨全宽的水平线 → 绕该线上下镜像；
//    - 袖子：无对称线 → 不补全。
//    检测纯用几何特征（贯穿高度≥60%且居中 / 横跨宽度≥85%），不依赖图层号，兼容不同款式文件。
//    未选中裁片时自动对所有带M线的半片补全；手动选中仍优先。原半片保留、镜像片可分别移动。
// 5) 跳码弹窗：限制最大高度+可滚动；单位跟随 currentUnit；新增“一键等差”按码序填满档差。
//
// [FIX ROUND 3]
// 1) 归位按钮位于右侧裁片工具栏第一位（已完成，本轮保留并支持只归位选中裁片）。
// 2) 单位切换后自动居中（fitCounter++）。
// 3) 缝份修复：
//    - 单边失效根因：贴边判定用"到中心距离"反推，细长裁片永远判成四周缝 -> 改为按
//      所属裁片自身比例的绝对贴边距离判定，点边=单边，点内部=四周。
//    - 负数不内缩根因：widthsMm 被 coerceAtLeast(0f)、偏移量被 abs()、对话框要求 v>0
//      三处把负号吞掉 -> 新增 offsetClosedPolygonSigned 带符号偏移（正外扩/负内缩），
//      内缩量按最短边与近似内切半径限幅，避免自交翻转；对话框允许负数与 0 并加"外扩/内缩"快捷胶囊。
//    - 单边时其余边严格沿用原宽度；反推缝宽圆整到 0.1mm，等宽时统一为中位数，避免整圈抖动。
// 4) 弹窗：新增 AppDialog（贴屏幕上部、最大宽 330dp、深色配色 #111827/#334155）与 AppChip，
//    全部 15 处 AlertDialog 就地替换，浅色文字色统一换成深色主题可读色。
// 5) 文字：新增/编辑后 showTexts=true 且自动居中保证可见；渲染改为按实体 height*scale 取字号、
//    按 colorArgb 取颜色、支持 rotationDeg，选中画选框；双击文字打开样式弹窗（颜色/字高/旋转/删除）；
//    文字工具右侧新增 编辑字 / 字样式 / 删字 按钮，均走 commitModelChange 可撤销。

package com.example.dxfview

import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import kotlin.math.roundToInt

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
    BLACK("黑", Color(0xFF111827), 250)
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
    SELECT_PIECE("选裁片"),
    ROTATE_PIECE("旋转"),
    FLIP_PIECE("翻转"),
    POINT_TO_POINT("点平移"),
    ALIGN_PIECE("定位"),
    PIECE_RECTANGLE("矩形"),
    PIECE_CIRCLE("圆"),
    PIECE_POLYGON("多边形"),
    SEAM_ALLOWANCE("缝份"),
    SEAM_SWAP("缝份交换")
}

enum class LineToolSubMode(val label: String) {
    SELECT_LINE("选择线"),
    MOVE_LINE("移线"),
    POLYLINE("折线"),
    CIRCLE("圆"),
    RECTANGLE("矩形"),
    POLYGON("多边形"),
    DIVIDE("等分"),
    MOVE_POINTS("移动点"),
    ADD_BY_TAP("增加点"),
    REMOVE_BY_TAP("删除点")
}

enum class MeasureSubMode {
    TWO_POINTS,
    LINE,
    AREA
}

enum class DivideSubMode {
    ON_LINE,
    TWO_POINTS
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
        override val ownerPieceId: Int? = null,
        // 文字来源标记：false=DXF/其他文件自带标注（导出 PDF 时过滤），
        // true=用户在软件内新建/编辑/复制的文字（导出 PDF 时保留）。
        val userText: Boolean = false
    ) : DxfEntity()
}

// 缝份交换快照：保存交换前两条线的完整实体，保证“再点一次换回”能精确还原角色与几何归属
data class SeamSwapRoleSnap(
    val outline: DxfEntity.PolylineEntity,
    val seam: DxfEntity.PolylineEntity
)

data class DxfModel(
    val entities: List<DxfEntity>,
    val minX: Float,
    val minY: Float,
    val maxX: Float,
    val maxY: Float,
    val isBinaryDxf: Boolean = false,
    // 全码放码：同一裁片名在多个尺码下的实体分组（从 DXF 块名「裁片名_尺码」识别）
    val gradedGroups: List<GradedPieceGroup> = emptyList(),
    // 实体id -> (裁片名, 尺码)
    val gradedIdMeta: Map<Int, GradedPieceRef> = emptyMap(),
    // 全部尺码按从小到大排序
    val sizeOrder: List<String> = emptyList(),
    // 基准码：解析阶段从原始块的「SIZE:xx 且最近邻为 Material/Fabric/CATEGORY」识别并固化
    // （必须在元数据文字被过滤前提取，否则文字过滤后基码会退回 M）
    val detectedBaseSize: String? = null,
    // 裁片名(去尺码) -> 原纸版 Quantity 数量（同样在元数据文字被过滤前从块中提取）
    val pieceQtyByName: Map<String, Int> = emptyMap(),
    // 裁片名(去尺码) -> 原纸版面料 Material（同样在元数据文字被过滤前从块中提取）
    val pieceFabricByName: Map<String, String> = emptyMap()
)

// 全码放码：实体 -> (裁片名, 尺码)
data class GradedPieceRef(
    val baseName: String,
    val size: String
)

// 全码放码：一个裁片组 = 同名裁片在多个尺码下的全部实体（各尺码列表顺序与块展开顺序一致，可按下标配对）
data class GradedPieceGroup(
    val baseName: String,
    val sizeEntityIds: Map<String, List<Int>>
) {
    fun sizeOfEntity(entityId: Int): String? =
        sizeEntityIds.entries.firstOrNull { entityId in it.value }?.key
}

// 裁片信息：名称/尺码/面料/数量（排料用）/左右片翻转/布纹线
data class PieceInfo(
    val name: String = "",
    val size: String = "",
    val fabric: String = "",
    val qty: Int = 1,
    // 1对X翻转分成左右片：X=对折后的裁片对数（如 1对2 → 左右各1片，共2片）
    val pairFlip: Boolean = false,
    val pairCount: Int = 2,
    // 布纹线：0=原纸版(优先用 DXF 自带布纹线) 1=水平 2=垂直 3=手动（角度 grainAngleDeg）
    val grainMode: Int = 0,
    val grainAngleDeg: Float = 0f
)

// 常见尺码从小到大的排序表；未知尺码按出现顺序排在后面
private val GRADE_SIZE_ORDER = listOf(
    "XXS", "XS", "S", "M", "L", "XL", "2XL", "XXL", "3XL", "XXXL",
    "4XL", "5XL", "6XL", "7XL", "8XL"
)

private fun gradeSizeRank(size: String, appearanceIndex: Int): Int {
    val up = size.uppercase().trim()
    val idx = GRADE_SIZE_ORDER.indexOf(up)
    if (idx >= 0) return idx
    val num = up.filter { it.isDigit() }.toIntOrNull()
    if (num != null) return 100 + num
    return 1000 + appearanceIndex
}

private fun parseGradedBlockName(blockName: String): Pair<String, String>? {
    val trimmed = blockName.trim()
    if (trimmed.isEmpty()) return null
    // 尺码后缀：最后一个下划线后的字母数字段，如 XS / S / M / XL / 2XL / 42 等
    val li = trimmed.lastIndexOf('_')
    if (li <= 0 || li == trimmed.length - 1) return null
    val size = trimmed.substring(li + 1).uppercase().trim()
    val base = trimmed.substring(0, li).trim()
    if (base.isEmpty() || size.isEmpty()) return null
    val sizeOk = size in GRADE_SIZE_ORDER ||
        (size.length <= 3 && size.all { it.isLetterOrDigit() } && size.any { it.isLetter() || it.isDigit() })
    if (!sizeOk) return null
    // 排除误判：后缀是纯数字但长度超过3位（更像是编号而不是码）
    if (size.all { it.isDigit() } && size.length > 3) return null
    return base to size
}

/**
 * 判断一段 DXF TEXT 是否为制版软件写入的"元数据标注"（非用户文字）。
 * 这类文字（SIZE:/Piece Name:/Quantity:/CATEGORY:/Material:/Fabric:/ANNOTATION/#N 等）
 * 只在源 DXF 里说明裁片属性，导入后由裁片信息面板统一显示，画布上不再重复渲染。
 */
private fun isDxfMetaAnnotationText(text: String): Boolean {
    val t = text.trim()
    if (t.isEmpty()) return false
    val metaPrefixes = listOf(
        "SIZE", "PIECE NAME", "QUANTITY", "CATEGORY", "ANNOTATION",
        "MATERIAL", "FABRIC", "SIZE:", "STYLE", "PATTERN", "COLOR", "CODE", "ORDER", "SEASON"
    )
    val up = t.uppercase(Locale.ROOT)
    if (metaPrefixes.any { up.startsWith(it) }) return true
    // "# 1" / "#0" / "P1" 这类序号标注
    if (Regex("^#\\s*\\d+$").matches(t)) return true
    // NM / NM-xx：制版软件写入裁片的名称戳/编号占位符，非用户文字。
    if (Regex("^NM\\b", RegexOption.IGNORE_CASE).matches(t)) return true
    // 纯数字/小数（0.80、1、12.5 等）尺寸或序号标注。
    if (Regex("^[+-]?\\d+(\\.\\d+)?$").matches(t)) return true
    return false
}

/**
 * 全码 DXF 裁片块整理：解决"全码导入全是虚线、认不出裁片"。
 *
 * 服装 CAD 导出的全码 DXF，每个裁片块内的轮廓被拆成同一图层上多条首尾相接的
 * 开放 POLYLINE（group70=0、密集顶点近似曲线）；常规 isInternalLayer 会把未闭合
 * 多段线一律判为内部虚线，导致没有实线轮廓。
 *
 * 处理：
 *  1) 按图层把首尾相接（端点距离 < tol）的开放多段线串成闭合轮廓；
 *  2) 面积最大且闭合的那个图层 = 净样外轮廓（实线、非内部）；
 *     内缩一圈、与外轮廓近似的闭合图层 = 缝份线（虚线、内部）。
 *  3) 只有识别为全码块（块名可解析出尺码后缀）时才调用本函数，单码文件不受影响。
 *
 * 返回整理后的实体列表（保留 TEXT / LINE / CIRCLE 等原样）。
 */
/**
 * 从全码 DXF 的原始块（文字尚未被过滤）识别基准码。
 * 制版软件在每个裁片块的标注区列出所有尺码 SIZE:xx，只有基码那一行紧邻 Material/Fabric/CATEGORY 属性。
 * 取「最近邻文字是 Material/Fabric/CATEGORY」的 SIZE 行，多数投票得出基码（样本 19 块全票 L）。
 * 必须在元数据文字被过滤之前调用，否则文字过滤后 initGradedAndPieceInfo 会退回默认的 M。
 */
private fun detectBaseSizeFromBlocks(blocks: Map<String, List<DxfEntity>>): String? {
    val sizeRe = Regex("SIZE\\s*[:：]\\s*(\\S+)", RegexOption.IGNORE_CASE)
    val attrRe = Regex("Material|Fabric|CATEGORY", RegexOption.IGNORE_CASE)
    val votes = mutableListOf<String>()
    for ((_, ents) in blocks) {
        val texts = ents.filterIsInstance<DxfEntity.TextEntity>()
        if (texts.size < 2) continue
        for (te in texts) {
            val m = sizeRe.find(te.text) ?: continue
            var nearest: DxfEntity.TextEntity? = null
            var nd = Float.POSITIVE_INFINITY
            for (o in texts) {
                if (o.id == te.id) continue
                val d = hypot(o.position.x - te.position.x, o.position.y - te.position.y)
                if (d < nd) { nd = d; nearest = o }
            }
            val nb = nearest ?: continue
            if (attrRe.containsMatchIn(nb.text)) {
                val sz = m.groupValues[1].uppercase().trim().trim('"')
                if (sz.isNotEmpty()) votes.add(sz)
            }
        }
    }
    return votes.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
}

/**
 * 从全码 DXF 的原始块提取「裁片名 -> Quantity 数量」。
 * Quantity 文字会在 stitchFullGradeBlockEntities 里被当作元数据过滤，故必须在过滤前从块中固化。
 * 块名形如「裁片名_尺码」，同一裁片各尺码的 Quantity 一致，取最后一次出现即可。
 */
private fun detectPieceQtyFromBlocks(blocks: Map<String, List<DxfEntity>>): Map<String, Int> {
    val qtyRe = Regex("Quantity\\s*[:：]\\s*(\\d+)", RegexOption.IGNORE_CASE)
    val out = linkedMapOf<String, Int>()
    for ((blockName, ents) in blocks) {
        val parsed = parseGradedBlockName(blockName) ?: continue
        val base = parsed.first
        for (te in ents) {
            if (te !is DxfEntity.TextEntity) continue
            val m = qtyRe.find(te.text.trim()) ?: continue
            val q = m.groupValues[1].toIntOrNull() ?: continue
            out[base] = q.coerceIn(1, 9999)
        }
    }
    return out
}

/**
 * 从全码 DXF 的原始块提取「裁片名 -> 面料 Material/Fabric」映射。
 * Material 文字会在 stitchFullGradeBlockEntities 里被当作元数据过滤，故必须在过滤前从块中固化。
 * 块名形如「裁片名_尺码」，同裁片各尺码的面料一致，取首次出现即可。
 */
private fun detectPieceFabricFromBlocks(blocks: Map<String, List<DxfEntity>>): Map<String, String> {
    val matRe = Regex("(?:Material|Fabric)\\s*[:：]\\s*(\\S+)", RegexOption.IGNORE_CASE)
    val out = linkedMapOf<String, String>()
    for ((blockName, ents) in blocks) {
        val parsed = parseGradedBlockName(blockName) ?: continue
        val base = parsed.first
        if (out.containsKey(base)) continue
        for (te in ents) {
            if (te !is DxfEntity.TextEntity) continue
            val m = matRe.find(te.text.trim()) ?: continue
            val fab = m.groupValues[1].trim().trim('"')
            if (fab.isNotEmpty()) {
                out[base] = fab
                break
            }
        }
    }
    return out
}

private fun stitchFullGradeBlockEntities(src: List<DxfEntity>): List<DxfEntity> {
    val tol = 1.0f // 端点拼接容差（DXF 单位，通常为 mm；密集点近似曲线的接缝处坐标基本一致）

    // [内部线保留] stitch 只针对"轮廓角色层"(净样/缝份)拼接成闭合裁片；
    // 内部线层(如层8的省道/结构线/口袋线)必须原样保留，绝不能被拼成圈后整层删除。
    // 实测全码文件：层1净样7段→1链、层14缝份11段→1链，而层8内部线26段→15链，
    // 旧实现无条件拼接导致层8被误判成闭合圈后 consumedIds 删除整层 → 内部线大量丢失。
    fun isContourLayer(lay: String): Boolean {
        val u = lay.uppercase(Locale.ROOT)
        return lay == "0" || lay == "1" || lay == "14" ||
            u.contains("OUTLINE") || u.contains("CUT") || u.contains("SEAM") ||
            u.contains("FOLD") || lay.contains("净样") || lay.contains("缝份") ||
            lay.contains("轮廓") || lay.contains("裁片")
    }
    val byLayer = src.filterIsInstance<DxfEntity.PolylineEntity>()
        .filter { !it.closed && it.points.size >= 2 }
        .filter { isContourLayer(it.layer) }
        .groupBy { it.layer }

    val stitchedByLayer = linkedMapOf<String, DxfEntity.PolylineEntity>()
    val consumedIds = mutableSetOf<Int>()

    fun near(a: Pt2D, b: Pt2D) = abs(a.x - b.x) <= tol && abs(a.y - b.y) <= tol

    for ((layer, segs) in byLayer) {
        if (segs.size < 2) continue
        val remain = segs.toMutableList()
        val chains = mutableListOf<List<Pt2D>>()
        val layerConsumed = mutableSetOf<Int>()
        while (remain.isNotEmpty()) {
            val first = remain.removeAt(0)
            layerConsumed.add(first.id)
            val pts = first.points.toMutableList()
            var grew = true
            while (grew) {
                grew = false
                val tail = pts.last()
                // 在尾部接：找起点接 tail 的段
                val jTail = remain.indexOfFirst { near(it.points.first(), tail) }
                if (jTail >= 0) {
                    val s = remain.removeAt(jTail); layerConsumed.add(s.id)
                    s.points.drop(1).forEach { pts.add(it) }
                    grew = true
                    continue
                }
                // 在尾部接反向段：找终点接 tail 的段
                val jTailR = remain.indexOfFirst { near(it.points.last(), tail) }
                if (jTailR >= 0) {
                    val s = remain.removeAt(jTailR); layerConsumed.add(s.id)
                    s.points.dropLast(1).asReversed().forEach { pts.add(it) }
                    grew = true
                    continue
                }
                // 在头部接：找终点接 head 的段
                val head = pts.first()
                val jHead = remain.indexOfFirst { near(it.points.last(), head) }
                if (jHead >= 0) {
                    val s = remain.removeAt(jHead); layerConsumed.add(s.id)
                    val add = s.points.dropLast(1).asReversed()
                    add.forEach { pts.add(0, it) }
                    grew = true
                    continue
                }
            }
            chains.add(pts)
        }
        // 该图层拼出的链：点数>=4 且满足以下任一条件即为闭合轮廓：
        //  1) 首尾点距离 < tol（严格闭合，去掉末尾重复顶点）；
        //  2) [需求3/开口净样] 首尾落在同一竖线/横线上（dx 或 dy 差 <= closeTol），
        //     这是服装纸样"前片/后片"净样在对称轴处开口的典型形态——补一条直线即闭合，
        //     形状不变（该直线本就是净样的一部分）。closeTol 用链对角线比例，随缩放自适应。
        //  这样前片/后片的净样层(14)也能拼出闭合圈，生成实线裁片、可被选中并参与缝份交换。
        val closed = chains.mapNotNull { c ->
            if (c.size < 4) return@mapNotNull null
            if (near(c.first(), c.last())) {
                c.dropLast(1)
            } else {
                val diag = max(
                    c.maxOf { it.x } - c.minOf { it.x },
                    c.maxOf { it.y } - c.minOf { it.y }
                )
                val closeTol = max(tol, diag * 0.002f)
                val cdx = abs(c.first().x - c.last().x)
                val cdy = abs(c.first().y - c.last().y)
                if ((cdx <= closeTol || cdy <= closeTol) && polygonAreaAbs(c) > diag * diag * 0.001f) {
                    c // 近共线开口：直接作为闭合多边形（首尾两点连成一条边）
                } else {
                    null
                }
            }
        }
        if (closed.isEmpty()) continue // 拼不出闭合轮廓：本层碎段保持原样，不删除
        val best = closed.maxByOrNull { polygonAreaAbs(it) } ?: continue
        // 只有成功生成闭合轮廓后，才把这层的碎段从原列表移除
        consumedIds.addAll(layerConsumed)
        // 用该图层第一条段的模板生成一个闭合轮廓实体
        val template = segs.first()
        stitchedByLayer[layer] = template.copy(
            points = cleanClosedPolygonVertices(best),
            closed = true,
            isInternal = false,
            lineStyle = PolylineLineStyle.SOLID,
            ownerPieceId = null
        )
    }

    if (stitchedByLayer.isEmpty()) return src

    // 缝份毛样(外框)→虚线，净样裁片线(内框)→实线，形状(顶点坐标)完全不变。
    // [外框判定修正] 服装纸样里缝份毛样(外框)几何上必然包住净样、面积更大。
    //   实测用户两份 DXF(973329010283 / 973329010284)：层1 几何在外且面积均大于层14，
    //   之前硬编码"层14=外框"会把内层(层14)画成虚线、外层(层1)画成实线，正好画反
    //   （用户反馈"实线虚线反了、外框线成实线"）。统一改为按几何面积最大者判定外框，
    //   与层号/层名无关，两份文件都能正确：外层虚线缝份、内层实线净样。
    // [分不出裁片修复] 只有当拼出「≥2 个」闭合轮廓层时，才区分外框虚线缝份 / 内框实线净样。
    // 别的软件导出的 DXF（如 020302/030299）块内往往只有净样一层能拼出闭合圈：
    //   020302 层14缝份仅 1 段（几何首尾重合但 group70=0，stitch 因 segs.size<2 跳过）；
    //   030299 干脆没有缝份层。
    // 旧逻辑 outerLayer 总取"面积最大者"，只剩一层时这唯一净样就被判成 PIECE_SEAM_DASH 虚线，
    // 于是没有任何 isOuterSolidEntity 实线外轮廓 → assignPieceOwnershipOnLoad 归属全空、
    // initGradedAndPieceInfo 也挂不上裁片 → 界面表现为"打不开/分不出裁片"。
    // 只拼出一层时它就该是净样实线，保证至少一个可识别的裁片外轮廓；不影响有两层的旧文件。
    val outerLayer = if (stitchedByLayer.size >= 2) {
        stitchedByLayer.maxByOrNull { polygonAreaAbs(it.value.points) }?.key
    } else null
    val result = mutableListOf<DxfEntity>()
    for (e in src) {
        if (e is DxfEntity.PolylineEntity && e.id in consumedIds) {
            // 被拼接消费的碎段不再单独输出；闭合轮廓在下面统一插入
            continue
        }
        // 过滤 DXF 自带的元数据标注文字（SIZE:/Piece Name:/CATEGORY:/ANNOTATION/Quantity:/Material: 等）
        // 这些是制版软件写进块的说明行，不是用户文字；裁片信息由 pieceInfoLabels 统一显示，避免重复杂乱
        if (e is DxfEntity.TextEntity && isDxfMetaAnnotationText(e.text)) continue
        result.add(e)
    }
    for ((layer, poly) in stitchedByLayer) {
        val isOuter = layer == outerLayer
        result.add(
            poly.copy(
                // 外框(缝份)虚线、内框(净样)实线；只改线型与图层角色，坐标不变。
                // 外框带上 PIECE_SEAM 前缀，使 isSeamEntity/隐藏缝份/缝份交换/联动 全部识别。
                layer = if (isOuter) "PIECE_SEAM_DASH_${updateLayerWithStyle(layer, PolylineLineStyle.DASHED)}"
                        else updateLayerWithStyle(layer, PolylineLineStyle.SOLID),
                isInternal = isOuter,
                lineStyle = if (isOuter) PolylineLineStyle.DASHED else PolylineLineStyle.SOLID
            )
        )
    }
    return result
}

/**
 * 从 INSERT 展开记录里识别全码放码结构：
 * 同一裁片名（去尺码后缀）出现 ≥2 个尺码时，认定为放码裁片组。
 * 返回 (分组列表, 实体id映射, 全部尺码按序)。
 */
private fun buildGradedGroups(
    insertedIdsByBlock: Map<String, List<Int>>,
    orderCanonical: Boolean = true
): Triple<List<GradedPieceGroup>, Map<Int, GradedPieceRef>, List<String>> {
    if (insertedIdsByBlock.isEmpty()) return Triple(emptyList(), emptyMap(), emptyList())
    // baseName -> (size -> ids)，保持出现顺序
    val byBase = linkedMapOf<String, MutableMap<String, MutableList<Int>>>()
    var appearance = 0
    val orderSeen = linkedMapOf<String, Int>()
    for ((blockName, ids) in insertedIdsByBlock) {
        val parsed = parseGradedBlockName(blockName) ?: continue
        val (base, size) = parsed
        if (size !in orderSeen) orderSeen[size] = appearance++
        byBase.getOrPut(base) { linkedMapOf() }
            .getOrPut(size) { mutableListOf() }
            .addAll(ids)
    }
    val groups = mutableListOf<GradedPieceGroup>()
    val idMeta = mutableMapOf<Int, GradedPieceRef>()
    for ((base, sizeMap) in byBase) {
        // 只有一个尺码的不算放码组（普通单码块文件）
        if (sizeMap.size < 2) continue
        val sortedSizes = sizeMap.keys.sortedBy { gradeSizeRank(it, orderSeen[it] ?: 0) }
        val idsBySize = linkedMapOf<String, List<Int>>()
        for (s in sortedSizes) idsBySize[s] = sizeMap.getValue(s).toList()
        groups.add(GradedPieceGroup(base, idsBySize))
        for ((s, ids) in idsBySize) {
            for (id in ids) idMeta[id] = GradedPieceRef(base, s)
        }
    }
    val allSizes = groups.flatMap { it.sizeEntityIds.keys }.distinct()
        .sortedBy { gradeSizeRank(it, orderSeen[it] ?: 0) }
    return Triple(groups, idMeta, allSizes)
}

/**
 * 基码模式：把全码模型裁剪为「只含基准码那一套实体 + 所有非放码实体（用户自建文字/图形等）」。
 * 放码分组元数据保留但每码只留基准码，这样绘制遍历的实体数从数千降到数百，解决手机卡顿。
 * 基准码来自解析阶段固化的 detectedBaseSize（样本为 L）。
 */
private fun trimModelToBaseSize(m: DxfModel): DxfModel {
    val base = m.detectedBaseSize ?: return m
    if (m.gradedGroups.isEmpty() || base !in m.sizeOrder) return m
    val keepIds = LinkedHashSet<Int>()
    for (g in m.gradedGroups) {
        g.sizeEntityIds[base]?.let { keepIds.addAll(it) }
    }
    // 非放码实体（顶层文字、用户自建图形）始终保留
    m.entities.forEach { if (it.id !in m.gradedIdMeta) keepIds.add(it.id) }
    val keptEntities = m.entities.filter { it.id in keepIds }
    val keptIdMeta = m.gradedIdMeta.filterKeys { it in keepIds }
    val keptGroups = m.gradedGroups.map { g ->
        GradedPieceGroup(g.baseName, g.sizeEntityIds[base]?.let { mapOf(base to it) } ?: emptyMap())
    }
    val b = computeBounds(keptEntities)
    return m.copy(
        entities = keptEntities,
        minX = b[0], minY = b[1], maxX = b[2], maxY = b[3],
        gradedGroups = keptGroups,
        gradedIdMeta = keptIdMeta
    )
}

/**
 * 整体联动：给定若干实体 id，扩展出「同一裁片的所有尺码实体」。
 * 全码下一个裁片（各尺码）作为整体被选中/移动，而不只动被点到的那一码。
 * 注意：左右对称片（如 左前/右前）是不同的独立裁片，移动时互不联动——
 * 对称只用于「镜像补全」功能，绝不在此把左右片并进同一移动组。
 */
private fun expandPieceIdsToLinkedGroup(m: DxfModel, seedIds: Set<Int>): Set<Int> {
    val result = LinkedHashSet<Int>(seedIds)

    // [对称片联动] 对称生成的镜像与原片共用 ownerPieceId，逻辑上是"一个"裁片。
    // 把与种子实体同 owner 的所有实体纳入联动组，调左边/右边即可一起修改。
    // 注意：原始 DXF 的左右独立片（左前/右前）ownerPieceId 不同，不会被误并。
    val seedOwners = HashSet<Int>()
    seedIds.forEach { id ->
        val e = m.entities.firstOrNull { it.id == id }
        // 若种子本身就是锚点（owner 指向自己或为空），用其 id 作为 owner key
        val owner = e?.ownerPieceId ?: if (e != null && isOuterSolidEntity(e)) id else null
        if (owner != null) seedOwners.add(owner)
    }
    if (seedOwners.isNotEmpty()) {
        m.entities.forEach { e ->
            val owner = e.ownerPieceId ?: if (isOuterSolidEntity(e)) e.id else null
            if (owner != null && owner in seedOwners) result.add(e.id)
        }
    }

    if (m.gradedIdMeta.isEmpty() || m.gradedGroups.isEmpty()) return result
    val seedBases = LinkedHashSet<String>()
    seedIds.forEach { m.gradedIdMeta[it]?.baseName?.let { b -> seedBases.add(b) } }
    if (seedBases.isEmpty()) return result
    for (g in m.gradedGroups) {
        // 精确按裁片名匹配：左前与右前是不同裁片，不会被一起纳入
        if (g.baseName in seedBases) g.sizeEntityIds.values.forEach { result.addAll(it) }
    }
    return result
}

enum class CanvasTool {
    PIECE_TOOL,
    POINT_LINE_TOOL,
    MEASURE,
    TEXT_TOOL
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
    val label: String,
    val ownerPieceId: Int? = null
)

data class DividedLineMarker(
    val id: Int,
    val divisions: Int,
    val targetEntityId: Int? = null,
    val p1: Pt2D? = null,
    val p2: Pt2D? = null
)

private val PIECE_FILL_PALETTE_BASE = listOf(
    Color(0xFFEF4444),
    Color(0xFF3B82F6),
    Color(0xFF22C55E),
    Color(0xFFF59E0B),
    Color(0xFFA855F7),
    Color(0xFF06B6D4),
    Color(0xFFEC4899),
    Color(0xFF84CC16),
    Color(0xFFF97316),
    Color(0xFF6366F1)
)

private val AppDialogColorScheme by lazy {
    darkColorScheme(
        primary = Color(0xFF3B82F6),
        onPrimary = Color.White,
        surface = Color(0xFF111827),
        onSurface = Color(0xFFE5E7EB),
        surfaceVariant = Color(0xFF1F2937),
        onSurfaceVariant = Color(0xFF94A3B8),
        background = Color(0xFF0B1220),
        onBackground = Color(0xFFE5E7EB),
        outline = Color(0xFF334155),
        primaryContainer = Color(0xFF1E3A8A),
        onPrimaryContainer = Color(0xFFDBEAFE)
    )
}

/**
 * 统一风格弹窗：贴屏幕上部显示（不占屏幕中心）、宽度受控、深色配色与画布一致。
 * 参数与 AlertDialog 兼容，便于就地替换。
 */
@Composable
private fun AppDialog(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    confirmButton: (@Composable () -> Unit)? = null,
    dismissButton: (@Composable () -> Unit)? = null
) {
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .imePadding(),
            contentAlignment = Alignment.TopCenter
        ) {
            Surface(
                modifier = modifier
                    .statusBarsPadding()
                    .padding(start = 16.dp, top = 10.dp, end = 16.dp),
                shape = RoundedCornerShape(16.dp),
                color = Color(0xFF111827),
                border = BorderStroke(1.dp, Color(0xFF334155)),
                shadowElevation = 6.dp
            ) {
                MaterialTheme(colorScheme = AppDialogColorScheme) {
                    Column(
                        modifier = Modifier
                            .widthIn(max = 330.dp)
                            .padding(horizontal = 15.dp, vertical = 13.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        title?.let {
                            Column(modifier = Modifier.fillMaxWidth()) { it() }
                        }
                        text?.let {
                            Column(modifier = Modifier.fillMaxWidth()) { it() }
                        }
                        if (confirmButton != null || dismissButton != null) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                dismissButton?.let {
                                    Column { it() }
                                }
                                confirmButton?.let {
                                    Column(modifier = Modifier.padding(start = 4.dp)) { it() }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 深色小胶囊按钮，用于弹窗内的快捷切换（外扩/内缩、颜色选择等） */
@Composable
private fun AppChip(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    activeColor: Color = Color(0xFF2563EB),
    dotColor: Color? = null
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (active) activeColor else Color(0xFF1F2937))
            .border(
                1.dp,
                if (active) activeColor else Color(0xFF334155),
                RoundedCornerShape(10.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            if (dotColor != null) {
                Box(
                    modifier = Modifier
                        .size(11.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
            }
            Text(
                label,
                fontSize = 12.sp,
                color = if (active) Color.White else Color(0xFFCBD5E1)
            )
        }
    }
}

/**
 * 数值输入框：与原 OutlinedTextField 参数一致，额外做到「获得焦点即全选」。
 * 双击或点击输入框后直接敲数字就能替换旧值，不用先手动删除。
 */
@Composable
private fun AppNumField(
    value: String,
    onValueChange: (String) -> Unit,
    label: @Composable () -> Unit,
    singleLine: Boolean = true,
    modifier: Modifier = Modifier,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default
) {
    var fieldValue by remember {
        mutableStateOf(TextFieldValue(text = value, selection = TextRange(value.length)))
    }
    var focused by remember { mutableStateOf(false) }
    if (!focused && fieldValue.text != value) {
        fieldValue = TextFieldValue(text = value, selection = TextRange(value.length))
    }
    OutlinedTextField(
        value = fieldValue,
        onValueChange = { newValue ->
            fieldValue = newValue
            onValueChange(newValue.text)
        },
        modifier = modifier.onFocusChanged { state ->
            if (state.isFocused && !focused) {
                focused = true
                val t = fieldValue.text
                fieldValue = fieldValue.copy(selection = TextRange(0, t.length))
            } else if (!state.isFocused) {
                focused = false
            }
        },
        singleLine = singleLine,
        keyboardOptions = keyboardOptions,
        label = label,
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = Color(0xFFE5E7EB))
    )
}

private fun isSeamEntity(ent: DxfEntity): Boolean =
    ent.layer.contains("SEAM", ignoreCase = true) || ent.layer.contains("缝份")

private fun parseLineStyleFromLayer(layer: String, isInternal: Boolean): PolylineLineStyle {
    if (layer.contains("SEAM", ignoreCase = true) || layer.contains("缝份")) {
        return PolylineLineStyle.DASHED
    }
    val upper = layer.uppercase(Locale.ROOT)
    return when {
        upper.contains("ARROW") || upper.contains("DOTDASH") || layer.contains("箭头") || layer.contains("点划线") -> PolylineLineStyle.ARROW
        upper.contains("WAVE") || upper.contains("波浪") -> PolylineLineStyle.WAVE
        upper.contains("SOLID") || upper.contains("实线") -> PolylineLineStyle.SOLID
        upper.contains("DASH") || upper.contains("虚线") || isInternal -> PolylineLineStyle.DASHED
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

/** 把一条实体改为虚线（对称轴线约定为虚线）：同步 lineStyle/isInternal/layer。 */
private fun entityWithDashedLine(ent: DxfEntity): DxfEntity = when (ent) {
    is DxfEntity.LineEntity -> ent.copy(
        layer = updateLayerWithStyle(ent.layer, PolylineLineStyle.DASHED),
        isInternal = true, lineStyle = PolylineLineStyle.DASHED
    )
    is DxfEntity.PolylineEntity -> ent.copy(
        layer = updateLayerWithStyle(ent.layer, PolylineLineStyle.DASHED),
        isInternal = true, lineStyle = PolylineLineStyle.DASHED
    )
    is DxfEntity.ArcEntity -> ent.copy(
        layer = updateLayerWithStyle(ent.layer, PolylineLineStyle.DASHED),
        isInternal = true, lineStyle = PolylineLineStyle.DASHED
    )
    is DxfEntity.CircleEntity -> ent.copy(
        layer = updateLayerWithStyle(ent.layer, PolylineLineStyle.DASHED),
        isInternal = true, lineStyle = PolylineLineStyle.DASHED
    )
    else -> ent
}

/** 布纹线实体：原纸版布纹层(5/7/GRAIN/布纹)或程序生成的 GRAINLINE_ARROW。对称镜像时应跳过，避免一个裁片出现两条布纹线。 */
private fun isGrainEntity(ent: DxfEntity): Boolean {
    val layer = ent.layer
    return layer == "GRAINLINE_ARROW" || layer.contains("GRAINLINE", ignoreCase = true) ||
        isGrainLayerName(layer)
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

/**
 * 插入文件：把 incoming 实体重新编号（从 nextId 起，避免与当前文件 id 冲突），
 * 并重映射 ownerPieceId / 引用，然后追加到当前 model。返回新 model 与下一个可用 id。
 */
private fun reIdAndAppend(
    cur: DxfModel,
    incomingModel: DxfModel,
    nextId: Int
): Pair<DxfModel, Int> {
    val incoming = incomingModel.entities
    val idMap = HashMap<Int, Int>()
    var nid = nextId
    for (e in incoming) idMap[e.id] = nid++
    // [插入摆放] 把待插入文件整体平移到已打开文件右侧紧邻处、垂直居中对齐，
    // 避免两文件坐标原点不同导致插入图形离得很远（用户要求"放在边上不能离太远"）。
    // 只用几何实体算包围盒，避免远处文字/标注把位移拉偏。
    val dx: Float
    val dy: Float
    if (cur.entities.isEmpty() || incoming.isEmpty()) {
        dx = 0f; dy = 0f
    } else {
        val curB = computeBounds(cur.entities, includeTexts = false)
        val incB = computeBounds(incoming, includeTexts = false)
        val curW = curB[2] - curB[0]
        val incW = incB[2] - incB[0]
        val gap = max(max(curW, incW) * 0.05f, 0.5f)
        dx = curB[2] + gap - incB[0]
        dy = (curB[1] + curB[3]) * 0.5f - (incB[1] + incB[3]) * 0.5f
    }
    val remapped = incoming.map { e ->
        // 纯平移（angleDeg=0），保持形状与角度完全不变。
        val moved = if (dx != 0f || dy != 0f) transformEntity(e, dx, dy, Pt2D(0f, 0f), 0f) else e
        val newOwner = e.ownerPieceId?.let { idMap[it] ?: it }
        when (moved) {
            is DxfEntity.LineEntity -> moved.copy(id = idMap[e.id]!!, ownerPieceId = newOwner)
            is DxfEntity.PolylineEntity -> moved.copy(id = idMap[e.id]!!, ownerPieceId = newOwner)
            is DxfEntity.CircleEntity -> moved.copy(id = idMap[e.id]!!, ownerPieceId = newOwner)
            is DxfEntity.ArcEntity -> moved.copy(id = idMap[e.id]!!, ownerPieceId = newOwner)
            is DxfEntity.TextEntity -> moved.copy(id = idMap[e.id]!!, ownerPieceId = newOwner)
        }
    }
    // 重映射放码元数据：插入的全码文件仍能与原有裁片一样按码联动合并。
    val newIdMeta = incomingModel.gradedIdMeta.mapNotNull { (oldId, ref) ->
        idMap[oldId]?.let { it to ref }
    }.toMap()
    val newGroups = incomingModel.gradedGroups.map { g ->
        GradedPieceGroup(
            g.baseName,
            g.sizeEntityIds.mapValues { (_, ids) -> ids.mapNotNull { idMap[it] } }
        )
    }
    val all = cur.entities + remapped
    val b = computeBounds(all)
    return cur.copy(
        entities = all,
        minX = b[0], minY = b[1], maxX = b[2], maxY = b[3],
        gradedIdMeta = cur.gradedIdMeta + newIdMeta,
        gradedGroups = cur.gradedGroups + newGroups,
        // 尺码并集：两边放码尺码合并，保持顺序稳定
        sizeOrder = (cur.sizeOrder + incomingModel.sizeOrder.filter { it !in cur.sizeOrder }),
        detectedBaseSize = cur.detectedBaseSize ?: incomingModel.detectedBaseSize,
        pieceQtyByName = cur.pieceQtyByName + incomingModel.pieceQtyByName,
        pieceFabricByName = cur.pieceFabricByName + incomingModel.pieceFabricByName
    ) to nid
}

/**
 * 导入文字规整（保持每行是独立 TextEntity，不合并）：
 * 1) DXF 的方向向量常把横排文字误判成 90/270 度竖排，这里把接近竖直的角度纠正为横排；
 * 2) 位置几乎重合的多行文字按字高纵向拉开行距，避免叠成一团。
 */
private fun normalizeImportedTexts(model: DxfModel): DxfModel {
    val corrected = model.entities.map { ent ->
        if (ent is DxfEntity.TextEntity) {
            var rot = ((ent.rotationDeg % 360f) + 360f) % 360f
            val horizontal = when {
                abs(rot - 90f) < 30f -> 0f
                abs(rot - 270f) < 30f -> 0f
                abs(rot - 180f) < 30f -> 180f
                else -> null
            }
            if (horizontal != null) ent.copy(rotationDeg = horizontal) else ent
        } else ent
    }

    // 按 x 聚成"列"（x 差在 2 倍字高内视为同一列），列内按 y 降序，间距不足就下移
    val texts = corrected.filterIsInstance<DxfEntity.TextEntity>()
        .sortedByDescending { it.position.y }
    val moved = mutableMapOf<Int, Pt2D>()
    val columns = mutableListOf<MutableList<DxfEntity.TextEntity>>()
    for (t in texts) {
        val col = columns.firstOrNull { c ->
            c.any { abs(it.position.x - t.position.x) <= max(it.height, t.height) * 2f }
        }
        if (col != null) col.add(t) else columns.add(mutableListOf(t))
    }
    for (col in columns) {
        var prevBottom = Float.POSITIVE_INFINITY
        for (t in col.sortedByDescending { it.position.y }) {
            val h = max(t.height, 1f)
            val gap = h * 1.35f
            var y = t.position.y
            if (prevBottom != Float.POSITIVE_INFINITY && (prevBottom - t.position.y) < gap) {
                y = prevBottom - gap
            }
            if (abs(y - t.position.y) > 1e-3f) moved[t.id] = Pt2D(t.position.x, y)
            prevBottom = y
        }
    }
    if (moved.isEmpty()) return corrected.let {
        if (it === model.entities) model else model.copy(entities = it)
    }
    val out = corrected.map { ent ->
        if (ent is DxfEntity.TextEntity && moved.containsKey(ent.id)) {
            ent.copy(position = moved[ent.id]!!)
        } else ent
    }
    return model.copy(entities = out)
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

// ===== 折线切割多边形（线分割）几何工具 =====

/** 交点记录：point=坐标, cutSeg=折线段索引, tSeg=该段参数0..1, arcLen=沿折线累计弧长, polyEdge=多边形边索引, sPoly=边上参数0..1 */
private data class SplitCutHit(
    val point: Pt2D,
    val cutSeg: Int,
    val tSeg: Float,
    val arcLen: Float,
    val polyEdge: Int,
    val sPoly: Float
)

private data class PolygonSplitResult(
    val pieces: List<List<Pt2D>>,
    val cutEdge: List<Pt2D>
)

/** 线段 a-b 与 c-d 的交点，返回 (t: a→b 参数, u: c→d 参数)；平行/共线返回 null */
private fun segIntersectPoint(a: Pt2D, b: Pt2D, c: Pt2D, d: Pt2D): Pair<Float, Float>? {
    val rx = b.x - a.x; val ry = b.y - a.y
    val sx = d.x - c.x; val sy = d.y - c.y
    val denom = rx * sy - ry * sx
    if (abs(denom) < 1e-9f) return null
    val qpx = c.x - a.x; val qpy = c.y - a.y
    val t = (qpx * sy - qpy * sx) / denom
    val u = (qpx * ry - qpy * rx) / denom
    if (t in 0f..1f && u in 0f..1f) return t to u
    return null
}

/** 从 from 交点沿多边形正向（索引+1）走到 to 交点，返回边界弧点列（含首尾交点） */
private fun boundaryArcBetween(poly: List<Pt2D>, from: SplitCutHit, to: SplitCutHit): List<Pt2D> {
    val m = poly.size
    // 同一条边：按边上参数决定走短弧还是绕行长弧，保证 from→to 与 to→from 互补
    if (from.polyEdge == to.polyEdge && from.sPoly <= to.sPoly) {
        return listOf(from.point, to.point)
    }
    val result = mutableListOf<Pt2D>()
    result += from.point
    var edge = (from.polyEdge + 1) % m
    var guard = 0
    while (guard <= m) {
        result += poly[edge]
        if (edge == to.polyEdge) break
        edge = (edge + 1) % m
        guard++
    }
    result += to.point
    return result
}

/** 边界弧 + 切割边拼成闭合多边形；connector 方向由 arc 与 cutEdge 是否同向决定 */
private fun assembleSplitPoly(arc: List<Pt2D>, cutEdge: List<Pt2D>, arcForward: Boolean): List<Pt2D> {
    val result = arc.toMutableList()
    val connector = if (arcForward) cutEdge.asReversed() else cutEdge
    for (i in 1 until connector.size - 1) result += connector[i]
    return result
}

/** 去相邻重复点与首尾重复点 */
private fun cleanPolygonPoints(pts: List<Pt2D>): List<Pt2D> {
    if (pts.size < 3) return pts
    val out = mutableListOf<Pt2D>()
    for (p in pts) {
        if (out.isEmpty() || hypot(out.last().x - p.x, out.last().y - p.y) > 1e-4f) out += p
    }
    if (out.size >= 2 && hypot(out.first().x - out.last().x, out.first().y - out.last().y) < 1e-4f) {
        out.removeAt(out.lastIndex)
    }
    return out
}

/**
 * 用开放折线 cut 切割闭合多边形 poly，返回切开后的两个新多边形。
 * 取折线与边界沿折线方向最靠外的一对交点作为切入口/出口，中间折线顶点保留在切割边上。
 * 交点不足、或切出碎片过小则返回 null（视为未切中）。
 */
private fun splitPolygonByPolyline(poly: List<Pt2D>, cut: List<Pt2D>): PolygonSplitResult? {
    if (poly.size < 3 || cut.size < 2) return null
    val m = poly.size
    val bb = computeBounds(listOf(DxfEntity.PolylineEntity(id = 0, layer = "", points = poly, closed = true)))
    val diag = hypot(bb[2] - bb[0], bb[3] - bb[1])

    // [线分割] 把切割线沿首尾方向各延长一段（对角线×3），这样即使画在裁片内部、
    // 没延伸到周边，也能与裁片两侧边界相交、切成两块。折线中间形状保持不变。
    var workCut = cut
    val first = cut.first(); val second = cut[1]
    val last = cut.last(); val prev = cut[cut.size - 2]
    val ext = max(diag * 3f, 1f)
    fun extendFrom(p: Pt2D, toward: Pt2D): Pt2D {
        val dx = p.x - toward.x; val dy = p.y - toward.y
        val len = hypot(dx, dy)
        return if (len < 1e-6f) p else Pt2D(p.x + dx / len * ext, p.y + dy / len * ext)
    }
    val extendedHead = extendFrom(first, second)
    val extendedTail = extendFrom(last, prev)
    workCut = listOf(extendedHead) + cut + listOf(extendedTail)

    val cum = FloatArray(workCut.size)
    for (i in 1 until workCut.size) cum[i] = cum[i - 1] + hypot(workCut[i].x - workCut[i - 1].x, workCut[i].y - workCut[i - 1].y)

    val raw = mutableListOf<SplitCutHit>()
    for (ci in 0 until workCut.size - 1) {
        val a = workCut[ci]; val b = workCut[ci + 1]
        val segLen = cum[ci + 1] - cum[ci]
        for (pi in 0 until m) {
            val c = poly[pi]; val d = poly[(pi + 1) % m]
            val tu = segIntersectPoint(a, b, c, d) ?: continue
            val t = tu.first; val u = tu.second
            raw += SplitCutHit(
                point = Pt2D(a.x + t * (b.x - a.x), a.y + t * (b.y - a.y)),
                cutSeg = ci, tSeg = t, arcLen = cum[ci] + t * segLen,
                polyEdge = pi, sPoly = u
            )
        }
    }
    if (raw.size < 2) return null

    val eps = max(1e-4f, diag * 1e-5f)

    // 按沿折线弧长排序并去重（折线端点落在多边形顶点时会与两条边各产生一个交点）
    val uniq = mutableListOf<SplitCutHit>()
    for (h in raw.sortedBy { it.arcLen }) {
        if (uniq.any { hypot(it.point.x - h.point.x, it.point.y - h.point.y) < eps }) continue
        uniq += h
    }
    if (uniq.size < 2) return null
    val ha = uniq.first()
    val hb = uniq.last()
    if (hypot(ha.point.x - hb.point.x, ha.point.y - hb.point.y) < eps) return null

    // 切割边：折线上 ha → hb 的部分（保留中间折线顶点）
    val cutEdge = mutableListOf<Pt2D>()
    cutEdge += ha.point
    for (k in (ha.cutSeg + 1)..hb.cutSeg) if (k < workCut.size) cutEdge += workCut[k]
    cutEdge += hb.point

    val arcAB = boundaryArcBetween(poly, ha, hb)
    val arcBA = boundaryArcBetween(poly, hb, ha)
    val p1 = cleanPolygonPoints(assembleSplitPoly(arcAB, cutEdge, true))
    val p2 = cleanPolygonPoints(assembleSplitPoly(arcBA, cutEdge, false))
    val minArea = max(diag * diag * 0.001f, 1e-3f)
    if (p1.size < 3 || p2.size < 3) return null
    if (polygonAreaAbs(p1) < minArea || polygonAreaAbs(p2) < minArea) return null
    return PolygonSplitResult(listOf(p1, p2), cutEdge)
}

/**
 * 沿切割折线生成“单条分割缝份线”：把 cutEdge 每段按外法线偏移 dist 后连成开放折线。
 * 外侧方向由 awayFrom（该新片的质心）确定——缝份落在裁片外侧。
 * 只返回沿分割线的一条开放线，不围绕裁片四周（四周缝份沿用原片已有的）。
 */
private fun offsetCutEdgeSeamLine(cutEdge: List<Pt2D>, awayFrom: Pt2D, dist: Float): List<Pt2D> {
    if (cutEdge.size < 2) return emptyList()
    val n = cutEdge.size
    // 每段的外法线：取垂直于段方向、且指向远离 awayFrom 的一侧
    val offsets = mutableListOf<Pt2D>()
    for (i in 0 until n - 1) {
        val p = cutEdge[i]
        val q = cutEdge[i + 1]
        val dx = q.x - p.x
        val dy = q.y - p.y
        val len = hypot(dx, dy)
        if (len < 1e-6f) { offsets += Pt2D(0f, 0f); continue }
        var nx = -dy / len
        var ny = dx / len
        val midx = (p.x + q.x) * 0.5f
        val midy = (p.y + q.y) * 0.5f
        // 法线若朝向质心则取反，保证外扩
        if (nx * (midx - awayFrom.x) + ny * (midy - awayFrom.y) < 0f) { nx = -nx; ny = -ny }
        offsets += Pt2D(nx * dist, ny * dist)
    }
    if (offsets.isEmpty()) return emptyList()
    val out = mutableListOf<Pt2D>()
    out += Pt2D(cutEdge[0].x + offsets[0].x, cutEdge[0].y + offsets[0].y)
    for (i in 1 until n - 1) {
        // 相邻段偏移取平均，形成平滑接缝
        val mx = (offsets[i - 1].x + offsets[i].x) * 0.5f
        val my = (offsets[i - 1].y + offsets[i].y) * 0.5f
        out += Pt2D(cutEdge[i].x + mx, cutEdge[i].y + my)
    }
    out += Pt2D(cutEdge[n - 1].x + offsets.last().x, cutEdge[n - 1].y + offsets.last().y)
    return out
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
    if (isSeamEntity(ent)) return false
    if (ent.isInternal) return false
    if (ent.lineStyle == PolylineLineStyle.DASHED) return false
    return when (ent) {
        is DxfEntity.PolylineEntity -> ent.points.size >= 3
        is DxfEntity.LineEntity -> true
        is DxfEntity.ArcEntity -> true
        else -> false
    }
}

/**
 * 判断一条实体是否为“裁片内部的封闭镂空线”（需要挖洞的孔）：
 *  - 必须是闭合多段线(points>=3, closed)
 *  - 必须是实线(SOLID)且非缝份、非内部标记线、非文字
 *  - 必须整体落在某个裁片外轮廓内部（不与轮廓重合）
 * 这类线代表镂空：填色时用背景色挖空，不填色时强制红色且禁止改色。
 */
private fun isInnerHoleLine(ent: DxfEntity, entities: List<DxfEntity>): Boolean {
    // 只认“实线”：内部被画成实线的闭合线（闭合多边形 / 圆）视为镂空洞。
    if (ent.lineStyle != PolylineLineStyle.SOLID) return false
    // 缝份线与内部标记线不算洞
    if (isSeamEntity(ent)) return false

    val samples: List<Pt2D>
    when (ent) {
        is DxfEntity.PolylineEntity -> {
            if (!ent.closed || ent.points.size < 3) return false
            val holePoly = cleanClosedPolygonVertices(ent.points)
            if (holePoly.size < 3) return false
            samples = entitySamplePoints(ent)
        }
        is DxfEntity.CircleEntity -> {
            // 圆按 24 等分采样成一个圆的多边形
            val r = abs(ent.radius)
            if (r <= 1e-5f) return false
            samples = (0 until 24).map { i ->
                val a = (i * 2.0 * PI / 24.0).toFloat()
                Pt2D(
                    (ent.center.x + r * cos(a)).toFloat(),
                    (ent.center.y + r * sin(a)).toFloat()
                )
            }
        }
        else -> return false
    }
    if (samples.isEmpty()) return false
    // 性能预筛：先用被判定实体的采样点算包围盒；外层轮廓包围盒装不下就直接跳过，
    // 避免对每个候选都做 O(采样点×多边形边) 的点在多边形内测试（全码数千实体时这是主要耗时）。
    val sb = floatArrayOf(
        samples.minOf { it.x }, samples.minOf { it.y },
        samples.maxOf { it.x }, samples.maxOf { it.y }
    )
    val entPts = when (ent) {
        is DxfEntity.PolylineEntity -> cleanClosedPolygonVertices(ent.points)
        is DxfEntity.CircleEntity -> samples
        else -> emptyList()
    }
    val entArea = if (entPts.size >= 3) polygonAreaAbs(entPts) else 0f
    // 按图层约定：拼缝后净样轮廓层（如 1_SOLID）与缝份层（14_DASH）是同一裁片的角色分层。
    // 只有"明显小于外轮廓、且整体落在其内部"的实线圈才算镂空洞；两个面积相近的独立裁片
    // 上下叠放时不再互相判为洞（否则周边轮廓会变红并丢失裁片信息）。
    return entities.any { outer ->
        if (outer.id == ent.id) return@any false
        // [红线修复] 同一图层的闭合线互不算洞：DXF 净样层(层1)的每个闭合线都是同级独立裁片，
        // 大裁片包住小裁片（如口袋布、贴边放在主片内）时不应把小片判成红色镂空洞。
        if (outer.layer == ent.layer) return@any false
        if (outer !is DxfEntity.PolylineEntity || outer.points.size < 3 || !isOuterSolidEntity(outer)) return@any false
        val ob = computeBounds(listOf(outer))
        // 外轮廓包围盒必须能把被判定实体的包围盒整个装下，才可能是“洞”
        if (sb[0] < ob[0] - 1e-3f || sb[1] < ob[1] - 1e-3f || sb[2] > ob[2] + 1e-3f || sb[3] > ob[3] + 1e-3f) {
            return@any false
        }
        val outerArea = polygonAreaAbs(cleanClosedPolygonVertices(outer.points))
        // 真正镂空须显著小于外轮廓；阈值收紧到 30%，避免面积接近的同级裁片互判为洞。
        if (outerArea > 1e-3f && entArea > outerArea * 0.30f) return@any false
        // [内线识别精准] 真正的镂空必须完整落在裁片内部、与外轮廓边保持留白。
        // 贴着外轮廓底边/侧边的实线（净样分割线、结构线）不算洞，避免被误判成红色镂空线。
        val inset = min(ob[2] - ob[0], ob[3] - ob[1]) * 0.02f
        if (sb[0] - ob[0] < inset || ob[2] - sb[2] < inset ||
            sb[1] - ob[1] < inset || ob[3] - sb[3] < inset
        ) return@any false
        samples.count { p -> isPointInsidePolygon(p, outer.points) } * 2 >= samples.size
    }
}

/**
 * [性能] 一次性批量算出所有"洞线/内部闭合实线"的 id 集合，语义与逐条调用
 * [isInnerHoleLine] 完全一致，但用网格空间索引把 O(n²) 降为近似 O(n)。
 *
 * 背景：PDF 导入会提取出数千条闭合折线（实测样本 4116 条）。原渲染路径
 * `entities.filter { isInnerHoleLine(it, entities) }` 对每条都遍历全部实体，
 * 每条候选又重复 computeBounds/cleanClosedPolygonVertices/polygonAreaAbs，
 * 相当于上千万次带内存分配的重计算跑在组合重组/打开回调的主线程，界面卡死数分钟。
 *
 * 做法：先把所有"合法外轮廓候选"预计算包围盒/清洗顶点/面积各一次，按包围盒
 * 落入的网格桶建索引；判定某实体时只查它自身包围盒覆盖的桶，命中集合远小于 n。
 */
private fun computeHoleLineIds(entities: List<DxfEntity>): Set<Int> {
    if (entities.size < 2) return emptySet()

    // 候选外轮廓：必须是实线、非缝份、非内部标记、闭合且点数>=3（与 isInnerHoleLine 内外层判定一致）
    data class Outer(
        val id: Int,
        val layer: String,
        val pts: List<Pt2D>,
        val b: FloatArray,
        val area: Float
    )
    val outers = ArrayList<Outer>(entities.size)
    for (e in entities) {
        if (e !is DxfEntity.PolylineEntity || e.points.size < 3 || !isOuterSolidEntity(e)) continue
        val clean = cleanClosedPolygonVertices(e.points)
        if (clean.size < 3) continue
        // computeBounds(listOf(e)) 的等价快速实现（只含该折线自身的点与控制点）
        var minX = Float.POSITIVE_INFINITY; var minY = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY; var maxY = Float.NEGATIVE_INFINITY
        fun inc(p: Pt2D) {
            if (p.x.isFinite() && p.y.isFinite()) {
                if (p.x < minX) minX = p.x; if (p.y < minY) minY = p.y
                if (p.x > maxX) maxX = p.x; if (p.y > maxY) maxY = p.y
            }
        }
        for (p in e.points) inc(p)
        for (p in e.controlPoints) inc(p)
        e.centerPoint?.let(::inc)
        if (!minX.isFinite()) continue
        outers.add(Outer(e.id, e.layer, e.points, floatArrayOf(minX, minY, maxX, maxY), polygonAreaAbs(clean)))
    }
    if (outers.isEmpty()) return emptySet()

    // 网格索引：单元格边长 = 全体包围盒全局跨度 / GRID_N，使网格总数恒定（≈GRID_N²），
    // 单条轮廓最多占 GRID_N² 格，杜绝"某条超大轮廓按平均 cell 塌进上万格"的桶爆炸。
    var gMinX = Float.POSITIVE_INFINITY; var gMinY = Float.POSITIVE_INFINITY
    var gMaxX = Float.NEGATIVE_INFINITY; var gMaxY = Float.NEGATIVE_INFINITY
    for (o in outers) {
        if (o.b[0] < gMinX) gMinX = o.b[0]; if (o.b[1] < gMinY) gMinY = o.b[1]
        if (o.b[2] > gMaxX) gMaxX = o.b[2]; if (o.b[3] > gMaxY) gMaxY = o.b[3]
    }
    val GRID_N = 256
    val cell = max((gMaxX - gMinX), (gMaxY - gMinY)).coerceAtLeast(1e-3f) / GRID_N
    // (v - gMinX) 恒非负，toInt() 即向下取整，避免引入 kotlin.math.floor 依赖。
    fun cellOf(v: Float): Int = (((v - gMinX) / cell).toInt()).coerceIn(0, GRID_N - 1)
    val grid = Array(GRID_N * GRID_N) { ArrayList<Outer>() }
    fun keyOf(gx: Int, gy: Int) = gx * GRID_N + gy
    // 把每个外轮廓登记到其包围盒覆盖的所有格子
    for (o in outers) {
        val gx0 = cellOf(o.b[0]); val gx1 = cellOf(o.b[2])
        val gy0 = cellOf(o.b[1]); val gy1 = cellOf(o.b[3])
        for (gx in gx0..gx1) for (gy in gy0..gy1) {
            grid[keyOf(gx, gy)].add(o)
        }
    }

    val holeIds = HashSet<Int>()
    for (ent in entities) {
        // 与 isInnerHoleLine 前置条件一致
        if (ent.lineStyle != PolylineLineStyle.SOLID) continue
        val samples: List<Pt2D>
        val entPts: List<Pt2D>
        when (ent) {
            is DxfEntity.PolylineEntity -> {
                if (!ent.closed || ent.points.size < 3) continue
                val hp = cleanClosedPolygonVertices(ent.points)
                if (hp.size < 3) continue
                samples = entitySamplePoints(ent)
                entPts = hp
            }
            is DxfEntity.CircleEntity -> {
                val r = abs(ent.radius)
                if (r <= 1e-5f) continue
                samples = (0 until 24).map { i ->
                    val a = (i * 2.0 * PI / 24.0).toFloat()
                    Pt2D((ent.center.x + r * cos(a)).toFloat(), (ent.center.y + r * sin(a)).toFloat())
                }
                entPts = samples
            }
            else -> continue
        }
        if (samples.isEmpty()) continue
        var sbMinX = Float.POSITIVE_INFINITY; var sbMinY = Float.POSITIVE_INFINITY
        var sbMaxX = Float.NEGATIVE_INFINITY; var sbMaxY = Float.NEGATIVE_INFINITY
        for (p in samples) {
            if (p.x < sbMinX) sbMinX = p.x; if (p.y < sbMinY) sbMinY = p.y
            if (p.x > sbMaxX) sbMaxX = p.x; if (p.y > sbMaxY) sbMaxY = p.y
        }
        val entArea = if (entPts.size >= 3) polygonAreaAbs(entPts) else 0f

        // 只查自身包围盒覆盖的格子里的候选，避免全表扫描
        val gx0 = cellOf(sbMinX); val gx1 = cellOf(sbMaxX)
        val gy0 = cellOf(sbMinY); val gy1 = cellOf(sbMaxY)
        var isHole = false
        outerLoop@ for (gx in gx0..gx1) for (gy in gy0..gy1) {
            val bucket = grid[keyOf(gx, gy)]
            for (o in bucket) {
                if (o.id == ent.id) continue
                // [红线修复] 与 isInnerHoleLine 一致：同图层闭合线互不算洞；洞须显著小于外轮廓。
                if (o.layer == ent.layer) continue
                val b = o.b
                if (sbMinX < b[0] - 1e-3f || sbMinY < b[1] - 1e-3f ||
                    sbMaxX > b[2] + 1e-3f || sbMaxY > b[3] + 1e-3f
                ) continue
                if (o.area > 1e-3f && entArea > o.area * 0.30f) continue
                // [内线识别精准] 与 isInnerHoleLine 一致：镂空须完整落在裁片内部、与外轮廓边留白。
                val inset = min(b[2] - b[0], b[3] - b[1]) * 0.02f
                if (sbMinX - b[0] < inset || b[2] - sbMaxX < inset ||
                    sbMinY - b[1] < inset || b[3] - sbMaxY < inset
                ) continue
                if (samples.count { p -> isPointInsidePolygon(p, o.pts) } * 2 >= samples.size) {
                    isHole = true
                    break@outerLoop
                }
            }
        }
        if (isHole) holeIds.add(ent.id)
    }
    return holeIds
}

/** 原纸版布纹线图层：5/7 或名称含 GRAIN/布纹/WEFT/WARP。布纹识别与"不作为实线绘制"共用同一判定。 */
private fun isGrainLayerName(layer: String): Boolean {
    val up = layer.uppercase(Locale.ROOT)
    return up == "5" || up == "7" || up.startsWith("5-") || up.startsWith("7-") ||
        up.contains("GRAIN") || layer.contains("布纹") ||
        up.contains("WEFT") || up.contains("WARP")
}

/**
 * [需求1] 真正可作为"独立裁片"的外轮廓：
 * 满足基础外轮廓判定，且不能被另一条更大的裁片轮廓包住。
 * 被包住的闭合实线是"内部线/镂空线"（渲染为红色、不可改色），不能当成单独裁片。
 */
private fun isPieceOuter(ent: DxfEntity, entities: List<DxfEntity>): Boolean =
    isOuterSolidEntity(ent) && !isInnerHoleLine(ent, entities)

/**
 * [问题4] 线分割后新裁片的逐边缝份继承：
 *  - 落在切割线 cutEdge 上的边 = 新产生的切口边 → 用默认缝份 seamAllowanceMm；
 *  - 其余边来自原轮廓 → 继承原片对应边的缝份宽度（几何上找原轮廓中距离最近的边）；
 *    原片该边本无缝份(0/未记录)则保持 0，绝不改成默认值。
 * 返回长度 = newPts.size 的逐边宽度列表（与裁片轮廓顶点数一一对应）。
 */
private fun inheritSeamsForSplitPiece(
    newPts: List<Pt2D>,
    cutEdge: List<Pt2D>,
    oldPts: List<Pt2D>,
    oldSeamsMm: List<Float>?,
    defaultSeamMm: Float
): List<Float> {
    if (newPts.size < 3) return emptyList()
    // pieceEdgeSeamsMm 的宽度按 seamCanonicalPoly(piece.points) 边序存储，
    // 故新旧两边都以 canonical 顶点数为准对齐，避免去重后点数变化导致继承错位。
    val oldPoly = seamCanonicalPoly(oldPts)
    val oldWidths = when {
        oldSeamsMm == null -> emptyList()
        oldSeamsMm.size == oldPoly.size -> oldSeamsMm
        oldSeamsMm.size >= oldPoly.size -> oldSeamsMm.take(oldPoly.size)
        else -> emptyList()
    }
    // 新片同样走 canonical，保证返回长度与重建缝份时的 seamCanonicalPoly(pts).size 完全一致
    val newPoly = seamCanonicalPoly(newPts)
    if (newPoly.size < 3) return List(newPts.size) { 0f }
    val diag = max(polyDiagonal(newPoly), 1f)
    val cutTol = max(diag * 0.002f, 0.05f)
    return newPoly.indices.map { i ->
        val a = newPoly[i]
        val b = newPoly[(i + 1) % newPoly.size]
        val mid = Pt2D((a.x + b.x) * 0.5f, (a.y + b.y) * 0.5f)
        // 是否落在切割线上（两端点都贴近 cutEdge 折线，且中点也贴近）
        val onCut = if (cutEdge.size >= 2) {
            val segMin = (0 until cutEdge.size - 1).minOf { k ->
                distToSegment(mid, cutEdge[k], cutEdge[k + 1])
            }
            val endsOnCut = listOf(a, b).all { p ->
                (0 until cutEdge.size - 1).any { k -> distToSegment(p, cutEdge[k], cutEdge[k + 1]) <= cutTol }
            }
            segMin <= cutTol && endsOnCut
        } else false
        if (onCut) {
            defaultSeamMm
        } else {
            // 原轮廓边：找中点最近的原边，继承其缝份；无记录保持 0
            var bestW = 0f
            var bestD = Float.POSITIVE_INFINITY
            if (oldPoly.size >= 2 && oldWidths.isNotEmpty()) {
                for (j in oldPoly.indices) {
                    val d = distToSegment(mid, oldPoly[j], oldPoly[(j + 1) % oldPoly.size])
                    if (d < bestD) {
                        bestD = d
                        bestW = oldWidths.getOrElse(j) { 0f }
                    }
                }
                if (bestD > cutTol * 6f) bestW = 0f // 找不到对应原边，不凭空加缝份
            }
            bestW
        }
    }
}

/**
 * PDF 导入后按 DXF 的多裁片逻辑重新定角色（顶点坐标一律不改，形状不变）：
 *  - 剔除"矩形一样的框线"：页面背景矩形（包围盒≈整页）与图例/测量小框；
 *  - 【多裁片】互不包含的并列大闭合轮廓 = 各自独立裁片的净样实线，每片以自身 id 为锚点，
 *    不再全局指向单一 outer——这是"PDF 打开多个裁片被合并成一片、内部线丢失"的根因修复；
 *  - 被某净样包含的更小闭合轮廓 = 该片的内层净样/镂空，归属该片、保持实线；
 *  - 虚线 dash 碎段与内部线：按"点在其内"归属到所在裁片锚点，保留为内部虚线，绝不删除——
 *    早期版本把它们当"极小碎框"剔除导致裁片消失；本版即使不删除也必须设 ownerPieceId，
 *    否则选片时内部线不跟随、看起来像"没了"。
 *  注意：图层统一保留 "PDF_IMPORT"，避免破坏既有的 PDF 镂空/布纹/O(n²) 护栏。
 */
private fun applyPdfDxfRoles(model: DxfModel): DxfModel {
    val src = model.entities
    if (src.isEmpty()) return model
    val b0 = computeBounds(src)
    val pageDiag = max(b0[2] - b0[0], b0[3] - b0[1]).let { if (it > 1e-4f) it else 1f }
    val tol = max(pageDiag * 0.0015f, 0.05f)

    data class Ring(
        val id: Int, val pts: List<Pt2D>, val area: Float,
        val minX: Float, val minY: Float, val maxX: Float, val maxY: Float,
        val rep: Pt2D
    )
    fun mkRing(id: Int, raw: List<Pt2D>): Ring? {
        val c = cleanClosedPolygonVertices(raw)
        if (c.size < 3) return null
        val a = polygonAreaAbs(c)
        if (a <= 0f) return null
        val xs = c.map { it.x }; val ys = c.map { it.y }
        return Ring(
            id, c, a,
            xs.minOrNull() ?: 0f, ys.minOrNull() ?: 0f,
            xs.maxOrNull() ?: 0f, ys.maxOrNull() ?: 0f,
            polygonCentroid(c)
        )
    }
    fun near(a: Pt2D, b: Pt2D) = abs(a.x - b.x) <= tol && abs(a.y - b.y) <= tol

    // 将一个角色的所有折线拼接成闭合圈 + 剩余开放线（内部线）。
    // 本 App 导出 PDF 时，净样/缝份外框可能是一整条带 h 的闭合路径，也可能被拆成多段 m...S，
    // 这里统一处理：本身闭合的直接成圈，开放的按首尾相接拼链，拼不成圈的保留为内部线。
    fun stitchRole(list: List<DxfEntity.PolylineEntity>): Pair<List<Ring>, List<DxfEntity.PolylineEntity>> {
        val rings = mutableListOf<Ring>()
        val open = mutableListOf<DxfEntity.PolylineEntity>()
        for (e in list) {
            val c = cleanClosedPolygonVertices(e.points)
            if (e.closed || (c.size >= 3 && near(c.first(), c.last()))) {
                mkRing(e.id, e.points)?.let { rings.add(it) }
            } else if (e.points.size >= 2) {
                open.add(e)
            }
        }
        val remain = open.toMutableList()
        val leftovers = mutableListOf<DxfEntity.PolylineEntity>()
        while (remain.isNotEmpty()) {
            val first = remain.removeAt(0)
            val pts = first.points.toMutableList()
            var grew = true
            while (grew) {
                grew = false
                val tail = pts.last(); val head = pts.first()
                val jt = remain.indexOfFirst { near(it.points.first(), tail) }
                if (jt >= 0) {
                    val s = remain.removeAt(jt); s.points.drop(1).forEach { pts.add(it) }; grew = true; continue
                }
                val jtr = remain.indexOfFirst { near(it.points.last(), tail) }
                if (jtr >= 0) {
                    val s = remain.removeAt(jtr); s.points.dropLast(1).asReversed().forEach { pts.add(it) }; grew = true; continue
                }
                val jh = remain.indexOfFirst { near(it.points.last(), head) }
                if (jh >= 0) {
                    val s = remain.removeAt(jh); s.points.dropLast(1).asReversed().forEach { pts.add(0, it) }; grew = true; continue
                }
            }
            val cc = cleanClosedPolygonVertices(pts)
            if (cc.size >= 3 && near(cc.first(), cc.last())) {
                mkRing(first.id, pts)?.let { rings.add(it) }
            } else {
                leftovers.add(first.copy(points = pts))
            }
        }
        return rings to leftovers
    }

    val polys = src.filterIsInstance<DxfEntity.PolylineEntity>()
    // [PDF颜色角色] 颜色在解析阶段已编码进 layer：PDF_NET=黑净样、PDF_SEAM=深灰缝份/内部线。
    // 若文件不含这些标记（第三方 PDF），退回旧行为：全部按净样实线处理，不误删任何线。
    val netRaw = polys.filter { it.layer == "PDF_NET" }
    val seamRaw = polys.filter { it.layer == "PDF_SEAM" }
    val otherRaw = polys.filter { it.layer != "PDF_NET" && it.layer != "PDF_SEAM" }
    if (netRaw.isEmpty()) return model

    val (netRings, netOpen) = stitchRole(netRaw)
    val (seamRings, seamOpen) = stitchRole(seamRaw)
    if (netRings.isEmpty()) return model

    // 模板实体（保留 colorArgb 等字段）
    fun templateOf(id: Int): DxfEntity.PolylineEntity? =
        src.firstOrNull { it.id == id } as? DxfEntity.PolylineEntity

    fun inside(pt: Pt2D, r: Ring): Boolean =
        pt.x >= r.minX && pt.x <= r.maxX && pt.y >= r.minY && pt.y <= r.maxY &&
            isPointInsidePolygon(pt, r.pts)

    // [PDF裁片内外配对] 本 App 导出 PDF（填色开启）时，每个裁片会画出两个黑色闭合轮廓：
    //  净样(内圈，带填色) + 缝份毛样外框(外圈，仅描边)。解析后两者同为 PDF_NET 圈。
    //  若不做配对，一片会被拆成两个独立裁片（12 圈→12 片），缝份 owner 落空、
    //  裁片名挂到错圈 —— 即"插入 PDF 有些裁片未生成/缝份不跟随/裁片名没有"。
    //  按几何包含关系配对：被更大黑圈包含的小圈=净样(实线锚点)；包含者大圈=缝份外框(虚线,owner=净样)。
    //  面积比限 0.9~1.8，避免把远小于净样的口袋/镂空误当缝份对；无嵌套的简单 PDF 不受影响。
    val netN = netRings.size
    val ringParent = IntArray(netN) { -1 } // i 的直接外框(包含它的最小圈)
    for (i in 0 until netN) {
        for (j in 0 until netN) {
            if (i == j) continue
            if (netRings[j].area > netRings[i].area && inside(netRings[i].rep, netRings[j])) {
                if (ringParent[i] < 0 || netRings[j].area < netRings[ringParent[i]].area) ringParent[i] = j
            }
        }
    }
    val isSeamOuter = BooleanArray(netN) { false }
    val seamNetOwner = IntArray(netN) { -1 }
    for (j in 0 until netN) {
        val children = (0 until netN).filter { ringParent[it] == j }
        if (children.isEmpty()) continue
        val netIdx = children.maxByOrNull { netRings[it].area } ?: continue
        val ratio = netRings[j].area / netRings[netIdx].area
        if (ratio in 0.9f..1.8f) {
            isSeamOuter[j] = true
            seamNetOwner[j] = netIdx
        }
    }
    // 真正的净样裁片锚点（排除被降级为缝份外框的圈），供缝份圈/内部线归属使用
    val netAnchors = netRings.filterIndexed { idx, _ -> !isSeamOuter[idx] }

    // 净样圈 → 独立裁片锚点（实线），owner 指向自身。
    // 缝份外框圈 → 虚线 + PIECE_SEAM_DASH，owner 指向它包含的净样，随净样一起移动。
    val result = mutableListOf<DxfEntity>()
    // 文字与其它实体先原样保留（裁片名由此保留，extractPdfPieceInfo 才能带入）。
    src.forEach { e ->
        if (e !is DxfEntity.PolylineEntity) result.add(e)
    }
    for (idx in netRings.indices) {
        val net = netRings[idx]
        val t = templateOf(net.id) ?: continue
        if (isSeamOuter[idx]) {
            // 外圈(缝份毛样)：橙色虚线缝份，归属到它包含的小圈(净样)，随净样整片移动。
            result.add(
                t.copy(
                    layer = "PIECE_SEAM_DASH_PDF", points = net.pts, closed = true,
                    isInternal = true, lineStyle = PolylineLineStyle.DASHED,
                    ownerPieceId = netRings[seamNetOwner[idx]].id
                )
            )
        } else {
            // 净样内圈：实线裁片锚点，owner 指向自身。
            result.add(
                t.copy(
                    layer = "PDF_NET_SOLID", points = net.pts, closed = true,
                    isInternal = false, lineStyle = PolylineLineStyle.SOLID, ownerPieceId = net.id
                )
            )
        }
    }
    for (sr in seamRings) {
        val t = templateOf(sr.id) ?: continue
        // 被该缝份圈包含的最大净样锚点作为它的主人；归属只用净样锚点，不挂到缝份外框圈。
        val host = netAnchors.filter { inside(it.rep, sr) }.maxByOrNull { it.area }
        val isOuterSeam = host != null && sr.area >= host.area * 0.75f
        if (isOuterSeam) {
            result.add(
                t.copy(
                    layer = "PIECE_SEAM_DASH_PDF", points = sr.pts, closed = true,
                    isInternal = true, lineStyle = PolylineLineStyle.DASHED, ownerPieceId = host!!.id
                )
            )
        } else {
            // 内部闭合结构线：虚线、归属所在净样锚点，不当外框缝份。
            val owner = netAnchors.filter { inside(sr.rep, it) }.maxByOrNull { it.area }?.id ?: host?.id
            result.add(
                t.copy(
                    layer = "PDF_INNER_DASH", points = sr.pts, closed = true,
                    isInternal = true, lineStyle = PolylineLineStyle.DASHED, ownerPieceId = owner
                )
            )
        }
    }
    // 剩余开放线（内部线/结构线）：虚线、按起点归属所在净样锚点，绝不删除。
    for (line in netOpen + seamOpen + otherRaw) {
        val anchor = line.points.firstOrNull() ?: continue
        val owner = netAnchors.filter { inside(anchor, it) }.maxByOrNull { it.area }?.id
        result.add(
            line.copy(
                layer = "PDF_INNER_DASH", isInternal = true,
                lineStyle = PolylineLineStyle.DASHED, ownerPieceId = owner
            )
        )
    }
    val b = computeBounds(result)
    return model.copy(entities = result, minX = b[0], minY = b[1], maxX = b[2], maxY = b[3])
}

/**
 * [PDF裁片名恢复] 从导入 PDF 的文字实体里提取每个净样裁片的名称/尺码/面料/数量。
 * 本 App 另存 PDF 时按"名称 / 尺码 面料 / Quantity: N"三行写在裁片质心附近，
 * 重新打开时这些文字是标准 TextEntity（Skia ToUnicode）。这里按质心就近归属，
 * 只遍历少量净样外轮廓 × 文字实体，避免对成千上万折线跑 O(n²) 卡死主线程。
 */
private fun extractPdfPieceInfo(model: DxfModel): Map<Int, PieceInfo> {
    val texts = model.entities.filterIsInstance<DxfEntity.TextEntity>()
    if (texts.isEmpty()) return emptyMap()
    val nets = model.entities.filterIsInstance<DxfEntity.PolylineEntity>()
        .filter { it.points.size >= 3 && isOuterSolidEntity(it) }
    if (nets.isEmpty()) return emptyMap()
    val qtyRe = Regex("Quantity\\s*[:：]\\s*(\\d+)", RegexOption.IGNORE_CASE)
    val nameRe = Regex("Piece\\s*Name\\s*[:：]\\s*(.+)", RegexOption.IGNORE_CASE)
    val sizeRe = Regex("SIZE\\s*[:：]\\s*(\\S+)", RegexOption.IGNORE_CASE)
    val fabRe = Regex("(Fabric|Material)\\s*[:：]\\s*(.+)", RegexOption.IGNORE_CASE)
    val out = mutableMapOf<Int, PieceInfo>()
    for (net in nets) {
        val poly = cleanClosedPolygonVertices(net.points)
        if (poly.size < 3) continue
        val c = polygonCentroid(poly)
        val tol = max(polyDiagonal(poly) * 0.55f, 1f)
        var name = ""; var size = ""; var fab = ""; var qty = 1
        val near = texts.filter { hypot(it.position.x - c.x, it.position.y - c.y) <= tol }
            .sortedBy { it.position.y } // 导出时名称在最上、Quantity 在最下；y 方向按导出坐标
        near.forEach { te ->
            val t = te.text.trim()
            if (t.isEmpty()) return@forEach
            // 只跳过纯序号/#N/NM 这类非信息行；Quantity/SIZE/名称行正是要提取的内容，不能跳过。
            if (Regex("^#\\s*\\d+$").matches(t) || Regex("^NM\\b", RegexOption.IGNORE_CASE).matches(t) ||
                Regex("^[+-]?\\d+(\\.\\d+)?$").matches(t)
            ) return@forEach
            nameRe.find(t)?.let { name = it.groupValues[1].trim() }
            sizeRe.find(t)?.let { size = it.groupValues[1].trim() }
            fabRe.find(t)?.let { fab = it.groupValues[2].trim() }
            qtyRe.find(t)?.let { qty = it.groupValues[1].toIntOrNull()?.coerceIn(1, 9999) ?: 1 }
            // 纯名称行（导出第一行，非关键字、非数量/尺码/面料）：作为裁片名兜底。
            // PDF 导出的中文裁片名("领头/后片/前片/袖中")即此类，必须保留。
            val isKeywordLine = nameRe.containsMatchIn(t) || sizeRe.containsMatchIn(t) ||
                fabRe.containsMatchIn(t) || qtyRe.containsMatchIn(t)
            if (!isKeywordLine && !t.contains(":") && !t.contains("：") &&
                !t.equals("Quantity", ignoreCase = true) && t.length <= 40
            ) {
                if (name.isEmpty()) name = t
            }
        }
        if (name.isNotEmpty() || size.isNotEmpty() || fab.isNotEmpty()) {
            out[net.id] = PieceInfo(name = name, size = size, fabric = fab, qty = qty, grainMode = 0)
        }
    }
    return out
}

/**
 * 轻量 PDF 矢量路径提取：从 PDF 内容流读取 stroke/fill 路径并转成可编辑折线。
 * 仅解析矢量绘图命令（m/l/c/v/y/h/re/S/s/f 及 CTM:cm/q/Q），忽略文字与位图；失败返回空模型。
 */
private object PdfVectorParser {
    data class Mat(
        val a: Float = 1f, val b: Float = 0f, val c: Float = 0f,
        val d: Float = 1f, val e: Float = 0f, val f: Float = 0f
    ) {
        fun apply(x: Float, y: Float): Pt2D = Pt2D(a * x + c * y + e, b * x + d * y + f)
        // this 先作用，再作用 n（等价于 PDF 的 cm 累加）
        fun concat(n: Mat): Mat = Mat(
            a * n.a + c * n.b, b * n.a + d * n.b,
            a * n.c + c * n.d, b * n.c + d * n.d,
            a * n.e + c * n.f + e, b * n.e + d * n.f + f
        )
    }

    fun isPdf(bytes: ByteArray): Boolean = bytes.size >= 5 &&
        bytes[0] == 0x25.toByte() && bytes[1] == 0x50.toByte() &&
        bytes[2] == 0x44.toByte() && bytes[3] == 0x46.toByte() && bytes[4] == 0x2D.toByte()

    // PDF 字体 ToUnicode CMap：把字符码映射为 Unicode。Type3/CID 字体都靠它还原文字。
    private fun hexToUnicode(hex: String): String {
        val clean = hex.trim().trim('<', '>')
        if (clean.isEmpty() || clean.length % 2 != 0) return ""
        return try {
            String(clean.chunked(2).map { it.toInt(16).toByte() }.toByteArray(), Charsets.UTF_16BE)
        } catch (e: Exception) { "" }
    }

    // 字体名 -> cmap 映射集合。Skia 导出的 PDF 会把每个汉字/符号做成独立 Type3 字体，
    // 各自 ToUnicode 里 code 会重复（实测 code156 在 F6=领、F8=袖；code29 在 F5=a、F10=前）。
    // 旧实现把所有字体 cmap 合并成一个 map，后写覆盖先写，导致"领头"变"袖头"、
    // "Quantity"变"Qu前ntity"，裁片名称/数量全错。这里按字体资源名分别保存，解码时按当前字体取用。
    data class FontCmaps(val merged: Map<Int, String>, val byFont: Map<String, Map<Int, String>>)

    private fun parseCmapStream(objNum: Int, latin: String, bytes: ByteArray): Map<Int, String> {
        val result = mutableMapOf<Int, String>()
        val objRe = Regex("(?:^|[^\\d])$objNum\\s+0\\s+obj\\b")
        val om = objRe.find(latin) ?: return result
        val stIdx = latin.indexOf("stream", om.range.last + 1)
        if (stIdx < 0) return result
        var dataStart = stIdx + 6
        if (dataStart < latin.length && latin[dataStart] == '\r') dataStart++
        if (dataStart < latin.length && latin[dataStart] == '\n') dataStart++
        val dictOpen = latin.lastIndexOf("<<", stIdx)
        val dict = if (dictOpen >= 0 && stIdx - dictOpen < 512) latin.substring(dictOpen, stIdx) else ""
        var dataEnd = latin.indexOf("endstream", dataStart)
        if (dataEnd < 0) return result
        val lm = Regex("/Length\\s+(\\d+)(?!\\s+\\d+\\s+R)").find(dict)
        if (lm != null) {
            val n = lm.groupValues[1].toIntOrNull()
            if (n != null && n > 0 && dataStart + n <= bytes.size) dataEnd = dataStart + n
        }
        val cmapText = try {
            val raw = bytes.copyOfRange(dataStart, dataEnd)
            if (dict.contains("FlateDecode", ignoreCase = true))
                String(java.util.zip.InflaterInputStream(java.io.ByteArrayInputStream(raw)).use { it.readBytes() }, Charsets.ISO_8859_1)
            else String(raw, Charsets.ISO_8859_1)
        } catch (e: Exception) { return result }
        for (blk in Regex("beginbfchar([\\s\\S]*?)endbfchar").findAll(cmapText)) {
            for (p in Regex("<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>").findAll(blk.groupValues[1])) {
                val code = p.groupValues[1].toInt(16)
                val uni = hexToUnicode(p.groupValues[2])
                if (uni.isNotEmpty()) result[code] = uni
            }
        }
        for (blk in Regex("beginbfrange([\\s\\S]*?)endbfrange").findAll(cmapText)) {
            for (p in Regex("<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>").findAll(blk.groupValues[1])) {
                val lo = p.groupValues[1].toInt(16); val hi = p.groupValues[2].toInt(16)
                val base = p.groupValues[3].toInt(16)
                if (hi - lo > 256) continue
                for (c in lo..hi) {
                    try { result[c] = String(Character.toChars(base + (c - lo))) } catch (e: Exception) {}
                }
            }
        }
        return result
    }

    private fun parseUnicodeMaps(latin: String, bytes: ByteArray): FontCmaps {
        val merged = mutableMapOf<Int, String>()
        val byFont = mutableMapOf<String, Map<Int, String>>()
        // 字体资源名 -> 字体对象号（页面 /Font 字典中的 /F5 5 0 R 等）
        val fontNameToObj = linkedMapOf<String, Int>()
        for (fm in Regex("/(F\\d+)\\s+(\\d+)\\s+0\\s+R").findAll(latin)) {
            if (!fontNameToObj.containsKey(fm.groupValues[1]))
                fontNameToObj[fm.groupValues[1]] = fm.groupValues[2].toInt()
        }
        // 字体对象号 -> 其 /ToUnicode 对象号
        val objToTu = mutableMapOf<Int, Int>()
        for (om in Regex("(\\d+)\\s+0\\s+obj\\b([\\s\\S]*?)endobj").findAll(latin)) {
            val tu = Regex("/ToUnicode\\s+(\\d+)\\s+0\\s+R").find(om.groupValues[2]) ?: continue
            objToTu[om.groupValues[1].toInt()] = tu.groupValues[1].toInt()
        }
        // 优先按字体分别解析，解决 code 在不同字体重复导致的串字
        for ((name, objNum) in fontNameToObj) {
            val tu = objToTu[objNum] ?: continue
            val cm = parseCmapStream(tu, latin, bytes)
            if (cm.isNotEmpty()) byFont[name] = cm
        }
        // 兜底：合并所有 ToUnicode，供无字体字典 / 未知字体的 PDF 使用
        for (tu in objToTu.values) {
            for ((code, uni) in parseCmapStream(tu, latin, bytes)) merged[code] = uni
        }
        return FontCmaps(merged, byFont)
    }

    fun parse(bytes: ByteArray, startId: Int = 100000): DxfModel {
        val out = mutableListOf<DxfEntity>()
        var nextId = startId
        val latin = String(bytes, Charsets.ISO_8859_1)
        val fontCmaps = parseUnicodeMaps(latin, bytes)
        // 字节级定位 stream 数据：优先用字典里的 /Length N 精确截取（Skia/PdfDocument 均为内联数字），
        // 这样即使压缩二进制里偶然出现 "endstream" 字样也不会被提前截断（这是旧实现提取为空的根因之一）。
        // /Length 缺失或为间接引用时，退回搜索 endstream。
        var pos = 0
        val maxDecompressed = 12 * 1024 * 1024 // 单个流解压上限 12MB，防止异常大流卡死/OOM
        val lenRe = Regex("/Length\\s+(\\d+)(?!\\s+\\d+\\s+R)")
        var streamCount = 0
        val maxStreams = 4096 // 流数量上限，异常 PDF 兜底，配合 pos 前进保护彻底杜绝死循环
        while (true) {
            val sIdx = latin.indexOf("stream", pos)
            if (sIdx < 0) break
            // 排除把 "endstream" 里的 "stream" 当成新流起点（多流 PDF 常见）
            if (sIdx > 0 && latin[sIdx - 1] == 'd') {
                pos = sIdx + 6
                continue
            }
            if (streamCount++ >= maxStreams) break
            // stream 关键字后应跟 EOL（\r\n 或 \n）
            var dataStart = sIdx + 6
            if (dataStart < latin.length && latin[dataStart] == '\r') dataStart++
            if (dataStart < latin.length && latin[dataStart] == '\n') dataStart++

            // 取 stream 前最近的字典 <<...>>（不跨对象），从中解析 /Length 与 Filter。
            // 之前的 1200 字符模糊窗口会跨到上一个对象，取错 /Length 导致截取越界/混乱。
            val openIdx = latin.lastIndexOf("<<", sIdx)
            val dictHead = if (openIdx >= 0 && sIdx - openIdx <= 4096) latin.substring(openIdx, sIdx) else ""
            val useFlate = dictHead.contains("FlateDecode", ignoreCase = true)

            // 精确数据末端：优先用本字典内的 /Length
            val lenMatch = lenRe.find(dictHead)
            var dataEnd = -1
            if (lenMatch != null) {
                val n = lenMatch.groupValues[1].toLongOrNull()
                if (n != null && n > 0 && dataStart + n <= latin.length) dataEnd = dataStart + n.toInt()
            }
            if (dataEnd < 0) {
                val eIdx = latin.indexOf("endstream", dataStart)
                if (eIdx < 0) break
                dataEnd = eIdx
                while (dataEnd > dataStart && (latin[dataEnd - 1] == '\n' || latin[dataEnd - 1] == '\r')) dataEnd--
            }
            // 下一轮从本流数据末端之后继续；强制至少前进到 sIdx+6，杜绝死循环
            val nextSearch = maxOf(maxOf(dataEnd, dataStart), sIdx + 6)
            pos = if (nextSearch > pos) nextSearch else sIdx + 6

            try {
                var content: String
                if (useFlate) {
                    val raw = latin.substring(dataStart, dataEnd).toByteArray(Charsets.ISO_8859_1)
                    val inf = java.util.zip.InflaterInputStream(java.io.ByteArrayInputStream(raw))
                    val buf = inf.use { it.readBytes() }
                    if (buf.size > maxDecompressed) continue
                    content = String(buf, Charsets.ISO_8859_1)
                } else {
                    content = latin.substring(dataStart, dataEnd)
                }
                // Type3 字形 CharProc 流含 d0/d1 度量命令且无正文 BT：其轮廓已由文字对象表达，
                // 跳过可避免把每个字的笔画再导成碎线（多余且拖慢绘制）。
                val isGlyphProc = content.length < 20000 && !content.contains("BT") &&
                    Regex("\\bd[01]\\b").containsMatchIn(content)
                if (isGlyphProc) continue
                parseContent(content, out, fontCmaps) { nid -> nextId = maxOf(nextId, nid) }
            } catch (e: Exception) {
                // 单个流解析失败不影响其它流
                continue
            }
        }
        return buildPdfModel(out, startId)
    }

    /**
     * PDF 折线清理：只做"完全相同折线去重"，绝不改变任何保留线段的几何形状。
     * Type3 字形轮廓流已在 parse() 中按内容特征跳过；这里再对页面流里被重复描边的
     * 相同路径去重，减少实体数、加快绘制，且不移动/拼接任何点。
     */
    private fun buildPdfModel(raw: List<DxfEntity>, startId: Int): DxfModel {
        if (raw.isEmpty()) return DxfModel(emptyList(), 0f, 0f, 100f, 100f)
        val tol = 0.6f // pt，仅用于去重的坐标量化
        fun k(p: Pt2D) = "${Math.round(p.x / tol)},${Math.round(p.y / tol)}"
        val seen = HashSet<String>()
        val unique = mutableListOf<DxfEntity>()
        for (ent in raw) {
            val sig = when (ent) {
                is DxfEntity.PolylineEntity -> buildString {
                    append('P').append(if (ent.closed) 1 else 0)
                    for (pt in ent.points) append(k(pt)).append(';')
                }
                is DxfEntity.LineEntity -> "L${k(ent.start)}>${k(ent.end)}"
                else -> null // 文字等不去重
            }
            if (sig == null || seen.add(sig)) unique.add(ent)
        }
        val b = computeBounds(unique)
        return DxfModel(unique, b[0], b[1], b[2], b[3])
    }

    private fun parseContent(content: String, out: MutableList<DxfEntity>, fontCmaps: FontCmaps, noteId: (Int) -> Unit) {
        val toks = content.replace('\r', ' ').replace('\n', ' ')
            .split(Regex("\\s+")).filter { it.isNotEmpty() }
        val operands = java.util.ArrayDeque<Float>()
        val stack = java.util.ArrayDeque<Mat>()
        var ctm = Mat()
        val path = mutableListOf<List<Pt2D>>()
        var cur = mutableListOf<Pt2D>()

        // ---- [PDF颜色角色] 跟踪描边/填充颜色，区分缝份(深灰)与净样(黑) ----
        // 本 App 导出 PDF：净样轮廓=黑色(0 0 0 RG)，缝份外框/内部线=深灰(.2667 RG)。
        // 旧实现忽略 RG/rg，所有实体 layer=PDF_IMPORT，导致导入后无法区分净样/缝份、
        // 全部判实线、无橙色虚线缝份、裁片名也归不到净样。这里把颜色编码进 layer。
        var strokeGray = 1f   // 0=纯黑, 1=纯白；深灰≈0.2667
        var strokeR = -1f; var strokeG = -1f; var strokeB = -1f
        var strokeIsColor = false
        var fillGray = 1f
        var fillR = -1f; var fillG = -1f; var fillB = -1f
        var fillIsColor = false

        // ---- PDF 文本状态 ----
        var textMat = Mat()          // 当前文本矩阵
        var lineMat = Mat()          // 文本行矩阵
        var fontSize = 9f
        var leading = 0f
        var inText = false
        val textBuf = StringBuilder()
        var textStartPt: Pt2D? = null
        var textHeight = 9f
        var textRotDeg = 0f
        var pendingStr: String? = null
        // [字体串字修复] 跟踪当前 Tf 指定的字体资源名（如 /F5），按字体取各自 cmap。
        var currentFontTag: String? = null
        val twoByteCmap = fontCmaps.merged.keys.any { it > 0xFF } ||
            fontCmaps.byFont.values.any { m -> m.keys.any { it > 0xFF } }

        fun decodeStr(raw: String): String {
            val s = raw.trim()
            if (s.startsWith("<") && s.endsWith(">") && s.length >= 2) {
                val hex = s.substring(1, s.length - 1).filter {
                    it.isDigit() || it in 'a'..'f' || it in 'A'..'F'
                }
                val sb = StringBuilder()
                val step = if (twoByteCmap) 4 else 2
                // 优先用当前字体的独立 cmap；缺失时退回合并 cmap。
                val fontCmap = currentFontTag?.let { fontCmaps.byFont[it] }
                val active = if (fontCmap != null && fontCmap.isNotEmpty()) fontCmap else fontCmaps.merged
                var i = 0
                while (i + step <= hex.length) {
                    val code = hex.substring(i, i + step).toInt(16)
                    active[code]?.let { sb.append(it) }
                    i += step
                }
                return sb.toString()
            }
            if (s.startsWith("(") && s.endsWith(")")) {
                return s.substring(1, s.length - 1)
                    .replace("\\(", "(").replace("\\)", ")").replace("\\\\", "\\")
            }
            return ""
        }

        fun flushText() {
            inText = false
            val txt = textBuf.toString().trim()
            val p = textStartPt
            if (txt.isNotEmpty() && p != null) {
                val eid = 100000 + out.size
                out.add(
                    DxfEntity.TextEntity(
                        id = eid, layer = "PDF_IMPORT", position = p,
                        text = txt, height = textHeight, rotationDeg = textRotDeg,
                        isInternal = false, userText = true
                    )
                )
                noteId(eid + 1)
            }
            textBuf.setLength(0)
            textStartPt = null
        }

        fun addTextChar(raw: String?) {
            if (raw == null || !inText) return
            val decoded = decodeStr(raw)
            if (decoded.isEmpty()) return
            if (textStartPt == null) {
                val local = textMat.apply(0f, 0f)
                textStartPt = ctm.apply(local.x, local.y)
                textHeight = fontSize
                textRotDeg = (kotlin.math.atan2(textMat.b.toDouble(), textMat.a.toDouble()) * 180.0 / PI).toFloat()
            }
            textBuf.append(decoded)
        }

        fun submit(sub: List<Pt2D>, close: Boolean, isStroke: Boolean = true) {
            val pts = if (close && sub.size >= 2 &&
                (sub.first().x != sub.last().x || sub.first().y != sub.last().y)
            ) sub + listOf(sub.first()) else sub
            if (pts.size >= 2) {
                // [PDF颜色角色] 用当前描边/填充亮度判定角色：
                //   黑(<=0.12) → PDF_NET 净样实线；深灰(<=0.5) → PDF_SEAM 缝份/内部线。
                val v = if (isStroke) {
                    if (strokeIsColor) (strokeR + strokeG + strokeB) / 3f else strokeGray
                } else {
                    if (fillIsColor) (fillR + fillG + fillB) / 3f else fillGray
                }
                val roleLayer = when {
                    v <= 0.12f -> "PDF_NET"
                    v <= 0.50f -> "PDF_SEAM"
                    else -> "PDF_IMPORT"
                }
                val eid = 100000 + out.size
                out.add(
                    DxfEntity.PolylineEntity(
                        id = eid, layer = roleLayer, points = pts,
                        closed = close, isInternal = false, lineStyle = PolylineLineStyle.SOLID
                    )
                )
                noteId(eid + 1)
            }
        }
        fun closeCur() { if (cur.isNotEmpty()) { path.add(cur); cur = mutableListOf() } }
        fun isClosedByRepeat(sub: List<Pt2D>) =
            sub.size > 2 && sub.first().x == sub.last().x && sub.first().y == sub.last().y

        // [虚线还原] Skia 导出 PDF 时会把 DashPathEffect 虚线展平成大量"细长填充小矩形"
        // （本样本 4261 个，线宽约 0.65pt、dash 长约 8pt）。若逐个当作独立碎线导入，
        // 就会显示成"断线"且 owner 归属失败、内部线不跟随裁片。这里识别这类 dash 矩形，
        // 把同一 fill 操作里的所有 dash 段按出现顺序重连成一条连续虚线折线。
        fun dashRectPoints(sub: List<Pt2D>): List<Pt2D>? {
            val c = if (sub.size >= 2 && sub.first().x == sub.last().x && sub.first().y == sub.last().y)
                sub.dropLast(1) else sub
            if (c.size < 3 || c.size > 6) return null
            val xs = c.map { it.x }; val ys = c.map { it.y }
            val w = (xs.maxOrNull() ?: 0f) - (xs.minOrNull() ?: 0f)
            val h = (ys.maxOrNull() ?: 0f) - (ys.minOrNull() ?: 0f)
            val short = min(w, h); val long = max(w, h)
            // 细长 + 绝对尺寸很小（未缩放的 pt 坐标）才视为 dash 段，避免误并真实小矩形结构
            if (short <= 3.5f && long >= 4f && long >= short * 2.2f) return c
            return null
        }
        fun submitDashChain(centers: List<Pt2D>, close: Boolean) {
            if (centers.size < 2) return
            val pts = if (close && (centers.first().x != centers.last().x || centers.first().y != centers.last().y))
                centers + listOf(centers.first()) else centers
            val eid = 100000 + out.size
            out.add(
                DxfEntity.PolylineEntity(
                    id = eid, layer = "PDF_SEAM", points = pts, closed = close,
                    isInternal = true, lineStyle = PolylineLineStyle.DASHED
                )
            )
            noteId(eid + 1)
        }

        for (t in toks) {
            // PDF 文本字符串操作数：<hex> 或 (literal)；字典 <<...>> 不当字符串。
            if ((t.startsWith("<") && !t.startsWith("<<") && t.endsWith(">") && t.length >= 2) ||
                (t.startsWith("(") && t.endsWith(")"))
            ) {
                pendingStr = t
                continue
            }
            // [字体串字修复] 捕获 /F5 /F6 等字体资源名（Tf 前出现），供 decodeStr 按字体取 cmap
            if (t.length > 2 && t[0] == '/' && t[1] == 'F' && t.substring(2).all { it.isDigit() }) {
                currentFontTag = t.substring(1)
                continue
            }
            val n = t.toFloatOrNull()
            if (n != null) { operands.addLast(n); continue }
            when (t) {
                // ---- 文本对象命令 ----
                "BT" -> {
                    flushText()
                    inText = true; textMat = Mat(); lineMat = Mat()
                    leading = 0f; fontSize = 9f; pendingStr = null
                }
                "ET" -> { flushText(); pendingStr = null }
                "Tf" -> {
                    if (operands.isNotEmpty()) fontSize = operands.removeLast()
                }
                "Tm" -> {
                    if (operands.size >= 6) {
                        val f = operands.removeLast(); val e = operands.removeLast()
                        val d = operands.removeLast(); val c = operands.removeLast()
                        val b = operands.removeLast(); val a = operands.removeLast()
                        textMat = Mat(a, b, c, d, e, f); lineMat = textMat
                    }
                }
                "Td", "TD" -> {
                    if (operands.size >= 2) {
                        val ty = operands.removeLast(); val tx = operands.removeLast()
                        if (t == "TD") leading = -ty
                        lineMat = Mat(1f, 0f, 0f, 1f, tx, ty).concat(lineMat)
                        textMat = lineMat
                    }
                }
                "T*" -> {
                    lineMat = Mat(1f, 0f, 0f, 1f, 0f, -leading).concat(lineMat)
                    textMat = lineMat
                }
                "Tj", "TJ", "'", "\"" -> {
                    addTextChar(pendingStr)
                    pendingStr = null
                }
                "m" -> {
                    if (operands.size >= 2) {
                        val y = operands.removeLast(); val x = operands.removeLast()
                        closeCur(); cur.add(ctm.apply(x, y))
                    }
                }
                "l" -> {
                    if (operands.size >= 2) {
                        val y = operands.removeLast(); val x = operands.removeLast()
                        cur.add(ctm.apply(x, y))
                    }
                }
                "c" -> {
                    if (operands.size >= 6) {
                        val y3 = operands.removeLast(); val x3 = operands.removeLast()
                        val y2 = operands.removeLast(); val x2 = operands.removeLast()
                        val y1 = operands.removeLast(); val x1 = operands.removeLast()
                        val p0 = cur.lastOrNull()
                        if (p0 == null) { operands.clear(); continue }
                        val p1 = ctm.apply(x1, y1); val p2 = ctm.apply(x2, y2); val p3 = ctm.apply(x3, y3)
                        for (k in 1..8) {
                            val u = k / 8f; val v = 1f - u
                            cur.add(
                                Pt2D(
                                    v * v * v * p0.x + 3 * v * v * u * p1.x + 3 * v * u * u * p2.x + u * u * u * p3.x,
                                    v * v * v * p0.y + 3 * v * v * u * p1.y + 3 * v * u * u * p2.y + u * u * u * p3.y
                                )
                            )
                        }
                    }
                }
                "v", "y" -> {
                    if (operands.size >= 4) {
                        val y3 = operands.removeLast(); val x3 = operands.removeLast()
                        val cy = operands.removeLast(); val cx = operands.removeLast()
                        val p0 = cur.lastOrNull()
                        if (p0 == null) { operands.clear(); continue }
                        val pc = ctm.apply(cx, cy); val p3 = ctm.apply(x3, y3)
                        for (k in 1..6) {
                            val u = k / 6f; val v = 1f - u
                            cur.add(
                                Pt2D(
                                    v * v * p0.x + 2 * v * u * pc.x + u * u * p3.x,
                                    v * v * p0.y + 2 * v * u * pc.y + u * u * p3.y
                                )
                            )
                        }
                    }
                }
                "h" -> closeCur()
                "re" -> {
                    if (operands.size >= 4) {
                        val hh = operands.removeLast(); val w = operands.removeLast()
                        val yy = operands.removeLast(); val xx = operands.removeLast()
                        closeCur()
                        val p1 = ctm.apply(xx, yy); val p2 = ctm.apply(xx + w, yy)
                        val p3 = ctm.apply(xx + w, yy + hh); val p4 = ctm.apply(xx, yy + hh)
                        path.add(listOf(p1, p2, p3, p4, p1))
                    }
                }
                "cm" -> {
                    if (operands.size >= 6) {
                        val ff = operands.removeLast(); val ee = operands.removeLast()
                        val dd = operands.removeLast(); val cc = operands.removeLast()
                        val bb = operands.removeLast(); val aa = operands.removeLast()
                        ctm = ctm.concat(Mat(aa, bb, cc, dd, ee, ff))
                    }
                }
                "q" -> stack.addLast(ctm)
                "Q" -> if (stack.isNotEmpty()) ctm = stack.removeLast()
                "S", "s" -> {
                    closeCur()
                    val forceClose = t == "s"
                    for (sub in path) submit(sub, forceClose || isClosedByRepeat(sub), isStroke = true)
                    path.clear(); cur.clear()
                }
                "f", "F", "f*", "B", "B*", "b", "b*" -> {
                    closeCur()
                    // [虚线还原] 深灰填充(PDF_SEAM)里若整组都是等宽细长 dash 矩形，说明这是
                    // Skia 展平的一条原始虚线：按出现顺序取各矩形中心点重连成一条 DASHED 折线。
                    // 这样既不再显示成断线，又作为单一实体可正确归属 ownerPieceId。
                    val fillV = if (fillIsColor) (fillR + fillG + fillB) / 3f else fillGray
                    val dashPts = if (fillV <= 0.50f && path.size >= 3) path.mapNotNull { dashRectPoints(it) } else emptyList()
                    if (dashPts.size == path.size && dashPts.size >= 3) {
                        val centers = dashPts.map { q ->
                            Pt2D(q.map { it.x }.average().toFloat(), q.map { it.y }.average().toFloat())
                        }
                        val d0 = hypot(centers.first().x - centers.last().x, centers.first().y - centers.last().y)
                        submitDashChain(centers, close = d0 <= 12f)
                    } else {
                        for (sub in path) submit(sub, isClosedByRepeat(sub), isStroke = false)
                    }
                    path.clear(); cur.clear()
                }
                "n" -> { path.clear(); cur.clear() }
                // [PDF颜色角色] 解析颜色操作符；Skia 用 "r g b RG"(描边)/"r g b rg"(填充)，
                // 也兼容灰度 "g G" 与 CMYK "k K"。颜色在 submit 时编码进 layer 前缀。
                "RG" -> {
                    if (operands.size >= 3) {
                        strokeB = operands.removeLast(); strokeG = operands.removeLast(); strokeR = operands.removeLast()
                        strokeIsColor = true
                    }
                    operands.clear()
                }
                "rg" -> {
                    if (operands.size >= 3) {
                        fillB = operands.removeLast(); fillG = operands.removeLast(); fillR = operands.removeLast()
                        fillIsColor = true
                    }
                    operands.clear()
                }
                "G" -> { if (operands.isNotEmpty()) { strokeGray = operands.removeLast(); strokeIsColor = false }; operands.clear() }
                "g" -> { if (operands.isNotEmpty()) { fillGray = operands.removeLast(); fillIsColor = false }; operands.clear() }
                "K", "k" -> { operands.clear() } // CMYK 近似：保持默认，不影响本 App 导出的 RGB PDF
                else -> operands.clear()
            }
        }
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

private fun isPolygonCounterClockwise(poly: List<Pt2D>): Boolean {
    var signedArea2 = 0.0
    val n = poly.size
    for (i in 0 until n) {
        val a = poly[i]
        val b = poly[(i + 1) % n]
        signedArea2 += a.x.toDouble() * b.y.toDouble() - b.x.toDouble() * a.y.toDouble()
    }
    return signedArea2 > 0.0
}

private fun edgeOutwardNormal(a: Pt2D, b: Pt2D, isCcw: Boolean): Pt2D {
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

private fun cleanClosedPolygonVertices(poly: List<Pt2D>): List<Pt2D> {
    val clean = ArrayList<Pt2D>(poly.size)
    for (p in poly) {
        if (clean.isEmpty() || hypot(p.x - clean.last().x, p.y - clean.last().y) > 1e-4f) {
            clean.add(p)
        }
    }
    if (clean.size >= 2 && hypot(clean.first().x - clean.last().x, clean.first().y - clean.last().y) <= 1e-4f) {
        clean.removeAt(clean.lastIndex)
    }
    return clean
}

private fun seamCanonicalPoly(poly: List<Pt2D>): List<Pt2D> {
    // 与 offsetClosedPolygonSigned 内部完全一致的 clean + dedupe，保证
    // 「命中边号 -> 记录宽度 -> 重建偏移」三处使用同一套顶点/边号，
    // 根治单边缝份要点好几次、同条边宽度忽大忽小的边号漂移问题。
    var clean = cleanClosedPolygonVertices(poly)
    if (clean.size < 3) return clean
    val diag = polyDiagonal(clean)
    val eps = max(diag * 2e-4f, 1e-6f)
    clean = dedupeClosedPoly(clean, eps)
    return clean
}

/** 闭合多边形第 i 条边的单位切向量（用于判断是否共线） */
private fun segmentTangent(poly: List<Pt2D>, i: Int): Pt2D {
    if (poly.size < 2) return Pt2D(1f, 0f)
    val a = poly[((i % poly.size) + poly.size) % poly.size]
    val b = poly[(((i + 1) % poly.size) + poly.size) % poly.size]
    val dx = b.x - a.x
    val dy = b.y - a.y
    val len = hypot(dx, dy)
    return if (len > 1e-6f) Pt2D(dx / len, dy / len) else Pt2D(1f, 0f)
}

private const val SEAM_FOLDBACK_MM = 15f

/** 多边形包围盒对角线，用于把容差、miter 上限等改成与裁片尺寸成比例 */
private fun polyDiagonal(poly: List<Pt2D>): Float {
    if (poly.isEmpty()) return 0f
    var minX = Float.MAX_VALUE
    var minY = Float.MAX_VALUE
    var maxX = -Float.MAX_VALUE
    var maxY = -Float.MAX_VALUE
    for (p in poly) {
        if (p.x < minX) minX = p.x
        if (p.y < minY) minY = p.y
        if (p.x > maxX) maxX = p.x
        if (p.y > maxY) maxY = p.y
    }
    return hypot(maxX - minX, maxY - minY)
}

/** 相对容差去重：DXF/Gerber 采样点很密，绝对容差 1e-4 会留下退化边从而产生尖刺 */
private fun dedupeClosedPoly(poly: List<Pt2D>, eps: Float): List<Pt2D> {
    if (poly.size < 2) return poly
    val out = ArrayList<Pt2D>(poly.size)
    for (p in poly) {
        if (out.isEmpty() || hypot(p.x - out.last().x, p.y - out.last().y) > eps) {
            out.add(p)
        }
    }
    while (out.size >= 3 && hypot(out.first().x - out.last().x, out.first().y - out.last().y) <= eps) {
        out.removeAt(out.lastIndex)
    }
    return out
}

/** 宽缝份凸角用圆弧(round)过渡，替代原先会自交的锯齿"反折角" */
private fun arcJoinPoints(vertex: Pt2D, nIn: Pt2D, nOut: Pt2D, radius: Float): List<Pt2D> {
    val a1 = atan2(nIn.y.toDouble(), nIn.x.toDouble())
    val a2 = atan2(nOut.y.toDouble(), nOut.x.toDouble())
    var delta = a2 - a1
    while (delta > PI) delta -= 2.0 * PI
    while (delta < -PI) delta += 2.0 * PI
    val steps = ((abs(delta) / PI) * 9.0).toInt().coerceIn(2, 9)
    val pts = ArrayList<Pt2D>(steps + 1)
    for (k in 0..steps) {
        val a = a1 + delta * k / steps
        pts.add(Pt2D(vertex.x + cos(a).toFloat() * radius, vertex.y + sin(a).toFloat() * radius))
    }
    return pts
}

/** 记录条数与当前顶点数不一致时按比例映射，避免缝份宽度错位到别的边 */
private fun resamplePerEdgeWidths(src: List<Float>, targetSize: Int): List<Float> {
    if (targetSize <= 0) return emptyList()
    if (src.isEmpty()) return List(targetSize) { 0f }
    if (src.size == targetSize) return src
    return List(targetSize) { i ->
        val pos = (i.toFloat() * src.size / targetSize).toInt().coerceIn(0, src.lastIndex)
        src[pos]
    }
}

/** 从已有缝份轮廓反推每条边的缝宽(mm)，替代写死的 10f 默认值 */
private fun inferPerEdgeWidthsMm(poly: List<Pt2D>, seamPoly: List<Pt2D>, mmPerUnit: Float): List<Float> {
    val n = poly.size
    val m = seamPoly.size
    if (n < 3 || m < 3) return List(n) { 0f }
    return List(n) { i ->
        val a = poly[i]
        val b = poly[(i + 1) % n]
        val samples = ArrayList<Float>(3)
        for (t in floatArrayOf(0.35f, 0.5f, 0.65f)) {
            val p = Pt2D(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)
            var best = Float.MAX_VALUE
            for (j in 0 until m) {
                val d = distToSegment(p, seamPoly[j], seamPoly[(j + 1) % m])
                if (d < best) best = d
            }
            if (best != Float.MAX_VALUE) samples.add(best)
        }
        if (samples.isEmpty()) {
            0f
        } else {
            samples.sort()
            val raw = samples[samples.size / 2] * mmPerUnit
            // 圆整到 0.1mm，避免反推抖动把整圈缝宽都改掉
            val mid = kotlin.math.round(raw * 10f) / 10f
            if (mid < 0.05f) 0f else mid
        }
    }
}

/**
 * 可变宽度偏移的顶点连接（图2标准服装CAD做法）：
 * - 每条边沿自身法线外推自身宽度(A=v+nIn*oIn, B=v+nOut*oOut)；
 * - 明确角点(转角正弦 >= 0.12)：两条偏移线求真实交点，形成 miter 尖角；
 * - 平缓/密集采样段(|cross|<0.12)：交点在无穷远，绝不求交，退化为法线外推，
 *   宽度突变时保留 A、B 两点做短斜接——根治曲线采样点冒锯齿长刺；
 * - 极尖角(交点距离 > 8×缝宽)：bevel 平切兜底，杜绝失控长刺。
 */
private fun variableOffsetJoinPoints(
    v: Pt2D,
    nIn: Pt2D,
    nOut: Pt2D,
    e1: Pt2D,
    e2: Pt2D,
    oIn: Float,
    oOut: Float
): List<Pt2D> {
    val ax = v.x + nIn.x * oIn
    val ay = v.y + nIn.y * oIn
    val bx = v.x + nOut.x * oOut
    val by = v.y + nOut.y * oOut
    val turn = e1.x * e2.y - e1.y * e2.x // cross(e1,e2)=sin(转角)
    if (abs(turn) < 0.12f) {
        // 平缓/近共线：法线外推，不求交（交点在无穷远，求交会爆炸成锯齿）
        if (abs(oIn - oOut) <= 1e-4f) {
            return listOf(Pt2D(bx, by))
        }
        // 单边宽度突变：保留前后两点，短斜接过渡
        return listOf(Pt2D(ax, ay), Pt2D(bx, by))
    }
    // 明确角点：求两条偏移直线的真实交点
    val dx = bx - ax
    val dy = by - ay
    val t1 = (dx * e2.y - dy * e2.x) / turn
    val px = ax + e1.x * t1
    val py = ay + e1.y * t1
    val joinLen = hypot(px - v.x, py - v.y)
    val maxJoin = max(max(abs(oIn), abs(oOut)) * 8f, 1e-3f)
    if (joinLen <= maxJoin) {
        return listOf(Pt2D(px, py)) // miter 尖角，正是图2效果
    }
    // 极尖角：bevel 平切，避免失控长刺
    return listOf(Pt2D(ax, ay), Pt2D(bx, by))
}

private fun offsetClosedPolygonWithVariableSeams(
    poly: List<Pt2D>,
    perSegmentOffsets: List<Float>,
    foldBackThresholdUnit: Float
): List<Pt2D> {
    var clean = cleanClosedPolygonVertices(poly)
    if (clean.size < 3) return poly

    val diag = polyDiagonal(clean)
    val eps = max(diag * 2e-4f, 1e-6f)
    clean = dedupeClosedPoly(clean, eps)
    val n = clean.size
    if (n < 3) return poly

    val offsets = FloatArray(n) { i -> abs(perSegmentOffsets.getOrElse(i) { 0f }) }
    // 全部为 0 时不再返回与轮廓重合的假缝份，交由调用方删除缝份线
    if (offsets.all { it <= 1e-5f }) return emptyList()

    val isCcw = isPolygonCounterClockwise(clean)

    val tangents = Array(n) { Pt2D(0f, 0f) }
    val normals = Array(n) { Pt2D(0f, 0f) }
    for (i in 0 until n) {
        val a = clean[i]
        val b = clean[(i + 1) % n]
        val dx = b.x - a.x
        val dy = b.y - a.y
        val len = hypot(dx, dy)
        if (len > eps) {
            tangents[i] = Pt2D(dx / len, dy / len)
            normals[i] = if (isCcw) Pt2D(dy / len, -dx / len) else Pt2D(-dy / len, dx / len)
        }
    }
    // 退化边继承相邻合法边的法线，杜绝 (0,0) 法线造成的失控交点
    for (i in 0 until n) {
        if (hypot(tangents[i].x, tangents[i].y) > 1e-5f) continue
        var j = (i - 1 + n) % n
        var guard = 0
        while (guard < n && hypot(tangents[j].x, tangents[j].y) <= 1e-5f) {
            j = (j - 1 + n) % n
            guard++
        }
        tangents[i] = tangents[j]
        normals[i] = normals[j]
    }

    val result = ArrayList<Pt2D>(n * 2)
    for (i in 0 until n) {
        val prevSeg = (i - 1 + n) % n
        val oIn = offsets[prevSeg]
        val oOut = offsets[i]
        val v = clean[i]

        if (oIn <= 1e-5f && oOut <= 1e-5f) {
            result.add(v)
            continue
        }

        val nIn = normals[prevSeg]
        val nOut = normals[i]
        // 图2做法：每条边沿自身法线外推自身宽度，角点用统一 miter/bevel 连接。
        // 平缓采样段不求交、不截断，彻底消除锯齿长刺；宽度突变处形成尖角对接。
        result.addAll(variableOffsetJoinPoints(
            v, nIn, nOut, tangents[prevSeg], tangents[i], oIn, oOut
        ))
    }
    return result
}

private fun offsetClosedPolygonOutward(
    poly: List<Pt2D>,
    offsetDist: Float,
    foldBackThresholdUnit: Float = Float.POSITIVE_INFINITY
): List<Pt2D> {
    val clean = cleanClosedPolygonVertices(poly)
    if (clean.size < 3 || abs(offsetDist) <= 1e-5f) return poly
    val uniformOffsets = List(clean.size) { offsetDist }
    return offsetClosedPolygonWithVariableSeams(clean, uniformOffsets, foldBackThresholdUnit)
}

/**
 * 带符号等距偏移：正值沿外法线外扩（加缝），负值沿内法线内缩（减缝/缩缝）。
 * 外扩尖角仍用圆弧过渡；内缩不会产生长刺，直接用角平分线交点并按 |offset|*3 限长。
 */
private fun offsetClosedPolygonSigned(
    poly: List<Pt2D>,
    signedOffsetsUnit: List<Float>,
    foldBackThresholdUnit: Float,
    maxInwardUnit: Float
): List<Pt2D> {
    var clean = cleanClosedPolygonVertices(poly)
    if (clean.size < 3) return poly

    val diag = polyDiagonal(clean)
    val eps = max(diag * 2e-4f, 1e-6f)
    clean = dedupeClosedPoly(clean, eps)
    val n = clean.size
    if (n < 3) return poly

    val offsets = FloatArray(n) { i ->
        var o = signedOffsetsUnit.getOrElse(i) { 0f }
        if (o < 0f) o = max(o, -maxInwardUnit)
        o
    }
    if (offsets.all { abs(it) <= 1e-5f }) return emptyList()

    val isCcw = isPolygonCounterClockwise(clean)

    val tangents = Array(n) { Pt2D(0f, 0f) }
    val normals = Array(n) { Pt2D(0f, 0f) }
    for (i in 0 until n) {
        val a = clean[i]
        val b = clean[(i + 1) % n]
        val dx = b.x - a.x
        val dy = b.y - a.y
        val len = hypot(dx, dy)
        if (len > eps) {
            tangents[i] = Pt2D(dx / len, dy / len)
            normals[i] = if (isCcw) Pt2D(dy / len, -dx / len) else Pt2D(-dy / len, dx / len)
        }
    }
    for (i in 0 until n) {
        if (hypot(tangents[i].x, tangents[i].y) > 1e-5f) continue
        var j = (i - 1 + n) % n
        var guard = 0
        while (guard < n && hypot(tangents[j].x, tangents[j].y) <= 1e-5f) {
            j = (j - 1 + n) % n
            guard++
        }
        tangents[i] = tangents[j]
        normals[i] = normals[j]
    }

    val result = ArrayList<Pt2D>(n * 2)
    for (i in 0 until n) {
        val prevSeg = (i - 1 + n) % n
        val oIn = offsets[prevSeg]
        val oOut = offsets[i]
        val v = clean[i]

        if (abs(oIn) <= 1e-5f && abs(oOut) <= 1e-5f) {
            result.add(v)
            continue
        }

        val target = when {
            abs(oIn) <= 1e-5f -> oOut
            abs(oOut) <= 1e-5f -> oIn
            else -> (oIn + oOut) * 0.5f
        }
        if (abs(target) <= 1e-5f) {
            result.add(v)
            continue
        }

        val nIn = normals[prevSeg]
        val nOut = normals[i]

        var bx = nIn.x + nOut.x
        var by = nIn.y + nOut.y
        val bl = hypot(bx, by)
        if (bl <= 1e-5f) {
            result.add(Pt2D(v.x + nOut.x * target, v.y + nOut.y * target))
            continue
        }
        bx /= bl
        by /= bl

        val cosHalf = max(bx * nOut.x + by * nOut.y, 1e-3f)
        val mag = abs(target)
        val miterLen = mag / cosHalf
        val cap = max(mag * 3f, 1e-4f)
        val useLen = min(miterLen, cap)

        if (target < 0f) {
            // 内缩：沿角平分线反方向推进，不做圆弧
            result.add(Pt2D(v.x - bx * useLen, v.y - by * useLen))
        } else {
            // 外扩（含反折宽缝）：统一走 miter/bevel 连接（见图2标准服装CAD做法）。
            // 明确角点求两条偏移线真实交点形成尖角；平缓密集采样段退化为法线外推、
            // 不求交不截断，宽度突变处形成尖角对接——根治曲线上满屏锯齿长刺。
            result.addAll(variableOffsetJoinPoints(
                v, nIn, nOut, tangents[prevSeg], tangents[i], oIn, oOut
            ))
        }
    }
    return result
}

/**
 * 内缩安全上限。
 * 旧版取「最短边的一半」与「面积/周长 ×0.8」的最小值，而 DXF 曲线裁片采样极密，
 * 最短边常只有 0.1cm 量级，于是 0.5cm 的内缩被误夹成 0.05cm（提示与实际不符的根因）。
 * 同时面积/周长只是真实内切半径的一半，再乘 0.8 等于只允许 40%。
 * 现改用真实内切半径 r = 2A/P，只在真的要塌成线时（0.95r）限幅，正常输入原样生效。
 */
private fun inwardOffsetLimitUnit(poly: List<Pt2D>): Float {
    val clean = cleanClosedPolygonVertices(poly)
    val n = clean.size
    if (n < 3) return 0f
    val area = polygonAreaAbs(clean)
    var per = 0f
    for (i in 0 until n) {
        per += hypot(clean[(i + 1) % n].x - clean[i].x, clean[(i + 1) % n].y - clean[i].y)
    }
    if (per <= 1e-6f || area <= 1e-9f) return 0f
    val inRadius = 2f * area / per
    return inRadius * 0.95f
}

private fun findContainingPieceAtPoint(
    pt: Pt2D,
    entities: List<DxfEntity>,
    tol: Float = 2.0f
): DxfEntity.PolylineEntity? {
    val outerPolys = entities.filterIsInstance<DxfEntity.PolylineEntity>()
        .filter { it.points.size >= 3 && isPieceOuter(it, entities) }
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
            if (chosenId != null) withOwnerPieceId(ent, chosenId)
            else if (ent is DxfEntity.PolylineEntity && ent.closed && ent.points.size >= 3 &&
                (ent.lineStyle == PolylineLineStyle.DASHED || ent.isInternal || isSeamEntity(ent))
            ) {
                // 缝份圈兜底归属：毛样虚线圈通常比净样实线大一圈（向外放缝），
                // 上面的 1.02f 包围盒上限会把它漏掉，导致导入转换时配不到内虚线。
                // 这里放宽：闭合虚线圈质心接近某裁片质心、面积在裁片 0.30~1.80 倍之间，
                // 归属综合分（面积差+质心距）最小的那个外轮廓。
                val seamPoly = cleanClosedPolygonVertices(ent.points)
                if (seamPoly.size >= 3) {
                    val area = polygonAreaAbs(seamPoly)
                    val center = polygonCentroid(seamPoly)
                    var bestId: Int? = null
                    var bestScore = Float.POSITIVE_INFINITY
                    for ((poly2, _, pArea) in pieceMeta) {
                        if (area < pArea * 0.30f || area > pArea * 1.80f) continue
                        val c2 = polygonCentroid(cleanClosedPolygonVertices(poly2.points))
                        val d = hypot(center.x - c2.x, center.y - c2.y)
                        val score = abs(area - pArea) + d * max(polyDiagonal(poly2.points), 1f) * 0.5f
                        if (score < bestScore) {
                            bestScore = score
                            bestId = poly2.id
                        }
                    }
                    if (bestId != null) withOwnerPieceId(ent, bestId) else ent
                } else {
                    ent
                }
            } else ent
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

/** 点 p 关于由 (a,b) 定义的无穷直线的镜像点 */
private fun reflectPointAboutLine(p: Pt2D, a: Pt2D, b: Pt2D): Pt2D {
    val dx = b.x - a.x
    val dy = b.y - a.y
    val len2 = dx * dx + dy * dy
    if (len2 < 1e-9f) return p
    // 投影到直线上的最近点 foot，镜像点 = 2*foot - p
    val t = ((p.x - a.x) * dx + (p.y - a.y) * dy) / len2
    val fx = a.x + t * dx
    val fy = a.y + t * dy
    return Pt2D(2f * fx - p.x, 2f * fy - p.y)
}

/** 把单个实体沿任意直线 (a,b) 反射，几何形状不变、分配调用方给定的新 id */
private fun reflectEntityAboutLine(ent: DxfEntity, a: Pt2D, b: Pt2D): DxfEntity {
    fun xf(p: Pt2D) = reflectPointAboutLine(p, a, b)
    return when (ent) {
        is DxfEntity.LineEntity -> ent.copy(start = xf(ent.start), end = xf(ent.end))
        is DxfEntity.PolylineEntity -> ent.copy(
            points = ent.points.map(::xf),
            controlPoints = ent.controlPoints.map(::xf),
            centerPoint = ent.centerPoint?.let(::xf)
        )
        is DxfEntity.CircleEntity -> ent.copy(center = xf(ent.center))
        is DxfEntity.ArcEntity -> {
            // 沿直线反射圆/圆弧：圆心镜像，起止角按直线方向角 θ 变换为 2θ - angle
            val theta = atan2(b.y - a.y, b.x - a.x)
            fun reflAng(deg: Float): Float {
                val r = Math.toRadians(deg.toDouble())
                val nr = 2.0 * theta - r
                return (((Math.toDegrees(nr) % 360) + 360) % 360).toFloat()
            }
            ent.copy(
                center = xf(ent.center),
                startAngleDeg = reflAng(ent.endAngleDeg),
                endAngleDeg = reflAng(ent.startAngleDeg)
            )
        }
        is DxfEntity.TextEntity -> ent.copy(position = xf(ent.position))
    }
}

// 对称线(M线)信息：vertical=true 表示垂直对称轴(左右镜像)，false 表示水平对称轴(上下镜像)
private data class MirrorAxis(val pivot: Pt2D, val vertical: Boolean)

/**
 * 从裁片实体组里检测原纸版的对称线（M线）。不依赖图层编号，纯用几何特征，兼容不同款式文件：
 *  - 垂直M线：贯穿裁片高度≥60%、且水平位置落在轮廓正中附近（前后片对折线）→ 左右镜像
 *  - 水平M线：横跨裁片宽度≥85% 的水平长线（领子对折线）→ 上下镜像
 * 返回 null 表示该裁片没有对称线（如袖子）。
 */
private fun detectMirrorAxisFromGroup(
    anchor: DxfEntity.PolylineEntity,
    group: List<DxfEntity>
): MirrorAxis? {
    val bb = entityBounds(anchor)
    val w = bb[2] - bb[0]
    val h = bb[3] - bb[1]
    if (w <= 0f || h <= 0f) return null
    val cx = (bb[0] + bb[2]) * 0.5f
    val tolX = w * 0.06f
    var vert: DxfEntity.LineEntity? = null
    var vertLen = 0f
    var horiz: DxfEntity.LineEntity? = null
    var horizLen = 0f
    for (le in group) {
        if (le !is DxfEntity.LineEntity) continue
        val dx = abs(le.end.x - le.start.x)
        val dy = abs(le.end.y - le.start.y)
        val len = hypot(dx, dy)
        // 垂直贯穿中线
        if (dx <= dy * 0.06f && dy >= h * 0.6f) {
            val lx = (le.start.x + le.end.x) * 0.5f
            if (abs(lx - cx) <= tolX && len > vertLen) {
                vert = le; vertLen = len
            }
        }
        // 水平横跨长线（贯穿宽度）
        if (dy <= dx * 0.06f && dx >= w * 0.85f && len > horizLen) {
            horiz = le; horizLen = len
        }
    }
    if (vert != null) return MirrorAxis(Pt2D((vert.start.x + vert.end.x) * 0.5f, 0f), true)
    if (horiz != null) return MirrorAxis(Pt2D(0f, (horiz.start.y + horiz.end.y) * 0.5f), false)
    return null
}

// 判断一条线段是否"像对称线"（用于布纹线识别时排除：避免把对称中线/横跨线误当布纹线）
private fun isMirrorLikeSegment(
    seg: Pair<Pt2D, Pt2D>,
    cx: Float,
    w: Float,
    h: Float
): Boolean {
    val dx = abs(seg.second.x - seg.first.x)
    val dy = abs(seg.second.y - seg.first.y)
    if (dx <= dy * 0.06f && dy >= h * 0.6f && abs((seg.first.x + seg.second.x) * 0.5f - cx) <= w * 0.06f) return true
    if (dy <= dx * 0.06f && dx >= w * 0.85f) return true
    return false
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

private fun insertPointAlongEntityAtTap(
    ent: DxfEntity,
    tapWorld: Pt2D,
    nextId: Int
): Pair<DxfEntity, Int>? = when (ent) {
    is DxfEntity.LineEntity -> {
        val mid = closestPointOnSegment(tapWorld, ent.start, ent.end)
        val poly = DxfEntity.PolylineEntity(
            id = ent.id,
            layer = ent.layer,
            points = listOf(ent.start, mid, ent.end),
            closed = false,
            isInternal = ent.isInternal,
            colorArgb = ent.colorArgb,
            dxfColorIndex = ent.dxfColorIndex,
            controlPoints = listOf(ent.start, mid, ent.end),
            arcControlFlags = listOf(false, false, false),
            isSmoothArc = false,
            sourceZipEntry = ent.sourceZipEntry,
            lineStyle = ent.lineStyle,
            strokeWidthPx = ent.strokeWidthPx,
            ownerPieceId = ent.ownerPieceId
        )
        poly to 1
    }
    is DxfEntity.PolylineEntity -> {
        val baseCtrl = (if (ent.controlPoints.isNotEmpty()) ent.controlPoints else ent.points).toMutableList()
        val baseFlags = MutableList(baseCtrl.size) { i -> ent.arcControlFlags.getOrElse(i) { false } }
        if (baseCtrl.size < 2) null
        else {
            var bestInsertAfter = 0
            var bestDist = Float.POSITIVE_INFINITY
            var bestProj = tapWorld
            for (i in 0 until baseCtrl.size - 1) {
                val proj = closestPointOnSegment(tapWorld, baseCtrl[i], baseCtrl[i + 1])
                val d = hypot(tapWorld.x - proj.x, tapWorld.y - proj.y)
                if (d < bestDist) {
                    bestDist = d
                    bestInsertAfter = i
                    bestProj = proj
                }
            }
            if (ent.closed && baseCtrl.size >= 3) {
                val projC = closestPointOnSegment(tapWorld, baseCtrl.last(), baseCtrl.first())
                val dClose = hypot(tapWorld.x - projC.x, tapWorld.y - projC.y)
                if (dClose < bestDist) {
                    bestInsertAfter = baseCtrl.lastIndex
                    bestProj = projC
                }
            }
            val newIdx = (bestInsertAfter + 1).coerceIn(0, baseCtrl.size)
            baseCtrl.add(newIdx, bestProj)
            baseFlags.add(newIdx, false)
            val rebuilt = rebuildEditedPolyline(ent, baseCtrl, baseFlags)
            rebuilt to newIdx
        }
    }
    else -> null
}

private fun walkAlongEntityFromEndpointByDistance(
    ent: DxfEntity,
    endpointPt: Pt2D,
    distFromEndpoint: Float
): Pt2D? {
    val absD = abs(distFromEndpoint)
    if (absD <= 1e-5f) return endpointPt

    val chain: List<Pt2D> = when (ent) {
        is DxfEntity.LineEntity -> {
            val dStart = hypot(endpointPt.x - ent.start.x, endpointPt.y - ent.start.y)
            val dEnd = hypot(endpointPt.x - ent.end.x, endpointPt.y - ent.end.y)
            if (dStart <= dEnd) listOf(ent.start, ent.end) else listOf(ent.end, ent.start)
        }
        is DxfEntity.PolylineEntity -> {
            val pts = ent.points
            if (pts.size < 2) return null
            var bestIdx = 0
            var bestD = Float.POSITIVE_INFINITY
            pts.forEachIndexed { idx, p ->
                val d = hypot(endpointPt.x - p.x, endpointPt.y - p.y)
                if (d < bestD) {
                    bestD = d
                    bestIdx = idx
                }
            }
            val n = pts.size
            if (ent.closed && n >= 3) {
                val fwd = ArrayList<Pt2D>(n + 1)
                for (i in 0 until n) fwd.add(pts[(bestIdx + i) % n])
                fwd.add(pts[bestIdx])
                fwd
            } else {
                val toEnd = ArrayList<Pt2D>(n - bestIdx)
                for (i in bestIdx until n) toEnd.add(pts[i])
                if (toEnd.size >= 2) {
                    toEnd
                } else {
                    val toStart = ArrayList<Pt2D>(bestIdx + 1)
                    for (i in bestIdx downTo 0) toStart.add(pts[i])
                    toStart
                }
            }
        }
        else -> return null
    }

    if (chain.size < 2) return null
    var rem = absD
    for (i in 0 until chain.size - 1) {
        val a = chain[i]
        val b = chain[i + 1]
        val segLen = hypot(b.x - a.x, b.y - a.y)
        if (segLen <= 1e-6f) continue
        if (rem <= segLen) {
            val t = rem / segLen
            return Pt2D(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)
        }
        rem -= segLen
    }
    return chain.last()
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


/**
 * 裁片下线宽度：直接等于设定的缝份宽度（设多少画多少）。
 * 旧版把 >1.5cm 的缝宽翻倍(w+w)当成"反折量"，导致设 2cm 却画出 4cm、多伸出 2cm，
 * 且角长度与实线不对称——已取消，缝份线就是实线等距外扩设定宽度的一条完整闭合线。
 */
private fun seamCutWidthsMm(widthsMm: List<Float>): List<Float> = widthsMm

/** 不再生成折转线：缝份只有一条等距线。保留函数以兼容调用点，恒为 0。 */
private fun seamFoldBackWidthsMm(widthsMm: List<Float>): List<Float> =
    widthsMm.map { 0f }

/**
 * 角点识别：转角超过阈值(约 28 度)的顶点视为「角」。
 * 用于「端点」显示——矩形 / 多边形 / 折边角都会亮出角点，
 * 曲线密采样的平滑段不会出现满屏端点；开折线额外包含首尾两点。
 */
private fun cornerIndices(poly: List<Pt2D>, closed: Boolean): List<Int> {
    val n = poly.size
    if (n < 3) return if (closed) emptyList() else List(n) { it }
    val cosLimit = 0.88f
    val out = ArrayList<Int>()
    for (i in 0 until n) {
        val a = if (closed) poly[(i - 1 + n) % n] else poly[if (i == 0) 1 else i - 1]
        val c = if (closed) poly[(i + 1) % n] else poly[if (i == n - 1) n - 2 else i + 1]
        val b = poly[i]
        var v1x = b.x - a.x
        var v1y = b.y - a.y
        var v2x = c.x - b.x
        var v2y = c.y - b.y
        val l1 = hypot(v1x, v1y)
        val l2 = hypot(v2x, v2y)
        if (l1 < 1e-5f || l2 < 1e-5f) continue
        v1x /= l1; v1y /= l1; v2x /= l2; v2y /= l2
        if (v1x * v2x + v1y * v2y < cosLimit) out.add(i)
    }
    if (!closed) {
        out.add(0)
        out.add(n - 1)
    }
    return out.distinct().sorted()
}

private fun radiusFromPolygonPerimeter(perimeter: Float, sides: Int): Float {
    val n = sides.coerceIn(3, 64)
    val sinTerm = sin(PI / n.toDouble()).toFloat()
    return if (sinTerm > 1e-5f) abs(perimeter) / (2f * n * sinTerm) else abs(perimeter) / (2f * PI.toFloat())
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

        // INSERT 展开记录：块名 -> 该块展开生成的实体id（按展开顺序），用于识别全码放码结构
        val insertedIdsByBlock = linkedMapOf<String, MutableList<Int>>()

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

                    // 记录本次 INSERT 展开生成的实体 id 区间（各实体分支内 nextId++ 连续递增）
                    val idsBeforeInsert = nextId
                    // 全码块：把同图层首尾相接的开放多段线拼接成闭合净样轮廓，避免出现"全虚线认不出裁片"
                    val blockSource = if (parseGradedBlockName(blockName) != null) {
                        stitchFullGradeBlockEntities(blocks[blockName].orEmpty())
                    } else {
                        blocks[blockName].orEmpty()
                    }
                    blockSource.forEach { bEnt ->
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
                    // 全码放码识别：记录块名 -> 展开生成的实体id
                    if (blockName.isNotBlank() && nextId > idsBeforeInsert) {
                        insertedIdsByBlock.getOrPut(blockName) { mutableListOf() }
                            .addAll(idsBeforeInsert until nextId)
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
        // 识别全码放码结构（块名「裁片名_尺码」、同裁片≥2个码）
        val (gradedGroups, gradedIdMeta, sizeOrder) = buildGradedGroups(insertedIdsByBlock)
        // 基码必须在 metadata 文字被 stitchFullGradeBlockEntities 过滤前，从原始块提取并固化
        val detectedBase = if (gradedGroups.isNotEmpty()) detectBaseSizeFromBlocks(blocks) else null
        val pieceQty = if (gradedGroups.isNotEmpty()) detectPieceQtyFromBlocks(blocks) else emptyMap()
        val pieceFabric = if (gradedGroups.isNotEmpty()) detectPieceFabricFromBlocks(blocks) else emptyMap()
        return DxfModel(
            ownedEntities, b[0], b[1], b[2], b[3], isBinaryDxf = false,
            gradedGroups = gradedGroups,
            gradedIdMeta = gradedIdMeta,
            sizeOrder = sizeOrder,
            detectedBaseSize = detectedBase,
            pieceQtyByName = pieceQty,
            pieceFabricByName = pieceFabric
        ) to nextId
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

    fun exportDxf(
        model: DxfModel,
        currentUnit: LengthUnit,
        out: OutputStream,
        pieceInfoMap: Map<Int, PieceInfo> = emptyMap()
    ) {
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
            // 另存时不重复写出旧的元数据标记文字（下面按 pieceInfoMap 统一重写）
            if (ent is DxfEntity.TextEntity && ent.layer == "PIECE_META") continue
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

        // [元数据带入] 把每个裁片的信息写成标准 TEXT 元数据，另存后再打开可原样提取
        // （原始全码 DXF 的这些文字在解析时被过滤，若另存不写回就会永久丢失裁片名/面料/尺码/片数）。
        for (ent in mmModel.entities) {
            if (ent !is DxfEntity.PolylineEntity || ent.points.size < 3 || !isPieceOuter(ent, mmModel.entities)) continue
            val info = pieceInfoMap[ent.id] ?: continue
            val c = polygonCentroid(cleanClosedPolygonVertices(ent.points))
            val bb = computeBounds(listOf(ent))
            val textH = max((bb[3] - bb[1]) * 0.045f, mmRatio * 3f)
            fun metaText(text: String, dy: Float) {
                pair(0, "TEXT")
                pair(8, "PIECE_META")
                pair(10, c.x)
                pair(20, c.y + dy)
                pair(30, 0.0)
                pair(40, textH)
                pair(1, text)
                pair(50, 0)
            }
            if (info.name.isNotBlank()) metaText("Piece Name: ${info.name}", textH * 3.6f)
            if (info.size.isNotBlank()) metaText("SIZE: ${info.size}", textH * 2.0f)
            if (info.fabric.isNotBlank()) metaText("Material: ${info.fabric}", textH * 0.4f)
            metaText("Quantity: ${info.qty}", -textH * 1.2f)
            if (info.pairFlip) metaText("PairFlip: ${info.pairCount}", -textH * 2.4f)
        }

        pair(0, "ENDSEC")
        pair(0, "EOF")
        out.write(sb.toString().toByteArray(Charset.forName("GB18030")))
        out.flush()
    }

    fun exportScaleOnePdf(
        model: DxfModel,
        unit: LengthUnit,
        out: OutputStream,
        includePieceFill: Boolean = false,
        fillAlpha: Float = 0.40f,
        pieceFillColorMap: Map<Int, Color> = emptyMap(),
        visibleIds: Set<Int>? = null,
        pieceInfoMap: Map<Int, PieceInfo> = emptyMap()
    ) {
        // 与屏幕所见一致：只导出当前可见实体集（全码仅基码一套）。
        // 全码文件若把 10 个尺码全部绘制，包围盒会横跨上万单位，生成超大页面导致 PDF 损坏/无法打开。
        val drawEntities = if (visibleIds != null) {
            model.entities.filter { it.id in visibleIds }
        } else model.entities
        val b = computeBounds(drawEntities, includeTexts = false)
        val minX = b[0]
        val minY = b[1]
        val maxX = b[2]
        val maxY = b[3]

        val mmPerUnit = unit.mmFactor
        val marginMm = 15f
        var widthMm = max((maxX - minX) * mmPerUnit + marginMm * 2f, 50f)
        var heightMm = max((maxY - minY) * mmPerUnit + marginMm * 2f, 50f)
        val mmToPt = 72.0 / 25.4

        // 页面尺寸安全上限：PDF 单页超过约 14400pt 时多数阅读器无法打开，
        // 且 Android PdfDocument 渲染超大页面易 OOM。超出则等比缩小页面与图形（保持比例）。
        val maxPagePt = 12000
        val rawW = widthMm * mmToPt
        val rawH = heightMm * mmToPt
        val shrink = max(1.0, max(rawW / maxPagePt, rawH / maxPagePt))
        if (shrink > 1.0) {
            widthMm /= shrink.toFloat()
            heightMm /= shrink.toFloat()
        }
        val contentScale = (1.0 / shrink).toFloat()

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
            // [导出改实线] 缝份外框/内部线一律画成连续实线，不再用 DashPathEffect。
            // 原因：Skia 导出 PDF 时会把虚线展平成大量填充小矩形，导入端拼回时极易
            // 产生"断线 + 满屏端点圆点"。改为实线后文件里只有连续 stroke 路径；
            // 导入端 applyPdfDxfRoles 依据颜色角色把深灰(DKGRAY)重建为外框虚线/内部
            // 线虚线、黑色重建为净样实线——即"导出实线、导入恢复实虚线"。
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.BLACK
            textSize = 9f
        }
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.parseColor("#C084FC")
            style = Paint.Style.STROKE
            strokeWidth = 1.1f
            // [导出改实线] 影子线同样画成连续实线，避免 Skia 展平成碎矩形。
        }

        // contentScale 在页面超限时 <1，等比缩小图形使其完整落在安全页面内
        val originXMm = (marginMm - minX * mmPerUnit) * contentScale
        val originYMm = (marginMm + maxY * mmPerUnit) * contentScale
        val effMmPerUnit = mmPerUnit * contentScale

        fun toPt(pt: Pt2D): Pair<Float, Float> {
            val xPt = ((originXMm + pt.x * effMmPerUnit) * mmToPt).toFloat()
            val yPt = ((originYMm - pt.y * effMmPerUnit) * mmToPt).toFloat()
            return xPt to yPt
        }

        if (includePieceFill) {
            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
            }
            for (ent in drawEntities) {
                val mapped = pieceFillColorMap[ent.id]
                if (ent is DxfEntity.PolylineEntity && ent.points.size >= 3 && isOuterSolidEntity(ent)) {
                    val baseColor = (mapped ?: PIECE_FILL_PALETTE_BASE[0]).copy(alpha = fillAlpha)
                    fillPaint.color = baseColor.toArgb()
                    val fillPath = android.graphics.Path()
                    val (fx, fy) = toPt(ent.points.first())
                    fillPath.moveTo(fx, fy)
                    for (idx in 1 until ent.points.size) {
                        val (px, py) = toPt(ent.points[idx])
                        fillPath.lineTo(px, py)
                    }
                    fillPath.close()
                    canvas.drawPath(fillPath, fillPaint)
                }
            }
        }

        fun paintFor(ent: DxfEntity): Paint {
            if (isSeamEntity(ent)) return dashPaint
            val customColor = ent.colorArgb
            val customW = ent.strokeWidthPx
            if (customColor != null || customW != null) {
                return Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = customColor ?: android.graphics.Color.BLACK
                    style = Paint.Style.STROKE
                    strokeWidth = ((customW ?: 2.2f) * 0.45f).coerceAtLeast(0.75f)
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                    // [导出改实线] 自定义颜色的线也统一画成连续实线，不设 DashPathEffect，
                    // 避免 Skia 展平虚线为碎矩形；导入端按颜色/角色恢复虚线样式。
                }
            }
            return if (ent.isInternal) dashPaint else basePaint
        }

        for (ent in drawEntities) {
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
                    val rPt = (ent.radius * effMmPerUnit * mmToPt).toFloat()
                    canvas.drawCircle(cx, cy, rPt, p)
                }
                is DxfEntity.ArcEntity -> {
                    val (cx, cy) = toPt(ent.center)
                    val rPt = (ent.radius * effMmPerUnit * mmToPt).toFloat()
                    val sweep = (ent.endAngleDeg - ent.startAngleDeg).let { diff ->
                        val norm = diff % 360f
                        if (norm <= 0f) norm + 360f else norm
                    }
                    canvas.drawArc(cx - rPt, cy - rPt, cx + rPt, cy + rPt, -ent.endAngleDeg, sweep, false, p)
                }
                is DxfEntity.TextEntity -> {
                    // 只导出用户在软件内新建/编辑/复制的文字；
                    // DXF/PDF 原文件自带的标注（NM、0.80、#序号、元数据等）不写入 PDF。
                    if (ent.userText) {
                        val (tx, ty) = toPt(ent.position)
                        textPaint.textSize = (ent.height * effMmPerUnit * mmToPt).toFloat().coerceIn(6f, 72f)
                        canvas.drawText(ent.text.replace("\n", " "), tx, ty, textPaint)
                        textPaint.textSize = 9f
                    }
                }
            }
        }

        // [PDF文字修复] 为每个可见裁片写出裁片信息文字（名称/尺码/面料/数量）。
        // 这些此前完全没写入 PDF（导出只画 userText 文字，而裁片信息是导入 metadata），
        // 导致另存 PDF 再打开时文字信息全丢。用 canvas.drawText 生成标准 PDF 文本对象，
        // Skia 会写入 ToUnicode 映射，App 的 PdfVectorParser 可原样解析成 TextEntity。
        val infoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.BLACK
            textSize = 9f
        }
        for (ent in drawEntities) {
            if (ent !is DxfEntity.PolylineEntity || ent.points.size < 3 || !isOuterSolidEntity(ent)) continue
            val info = pieceInfoMap[ent.id] ?: continue
            val c = polygonCentroid(cleanClosedPolygonVertices(ent.points))
            val bb = computeBounds(listOf(ent))
            val textHUnit = max((bb[3] - bb[1]) * 0.05f, 1f)
            val textH = (textHUnit * effMmPerUnit * mmToPt).toFloat().coerceIn(7f, 60f)
            infoPaint.textSize = textH
            val lines = buildList {
                if (info.name.isNotBlank()) add(info.name)
                val sub = buildString {
                    if (info.size.isNotBlank()) append(info.size)
                    if (info.fabric.isNotBlank()) {
                        if (isNotEmpty()) append(" ")
                        append(info.fabric)
                    }
                }
                if (sub.isNotBlank()) add(sub)
                add("Quantity: ${info.qty}")
            }
            var dy = 0f
            for (line in lines) {
                val (tx, ty) = toPt(Pt2D(c.x, c.y + textHUnit * (lines.size - 1) * 0.6f - dy))
                canvas.drawText(line, tx, ty, infoPaint)
                dy += textHUnit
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

/**
 * 在点击点 pt 附近查找最近的一条线段，返回其两个端点（用于“点选一条线作为对称轴”）。
 * 点线工具图层（CUSTOM_LINE）加权优先，避免在裁片轮廓边上误选。
 */
/** 命中线段结果：两端点 + 所属实体 id（供对称轴线改虚线用）。 */
private data class SegmentHit(val a: Pt2D, val b: Pt2D, val entId: Int)

private fun findNearestSegmentAtPoint(
    pt: Pt2D,
    entities: List<DxfEntity>,
    tolerance: Float
): SegmentHit? {
    var bestA: Pt2D? = null
    var bestB: Pt2D? = null
    var bestId = -1
    var bestScore = tolerance
    for (ent in entities) {
        if (ent is DxfEntity.TextEntity) continue
        val weight = if (ent.layer.startsWith("CUSTOM_LINE")) 0.35f else 1.0f
        when (ent) {
            is DxfEntity.LineEntity -> {
                val d = distToSegment(pt, ent.start, ent.end) * weight
                if (d < bestScore) { bestScore = d; bestA = ent.start; bestB = ent.end; bestId = ent.id }
            }
            is DxfEntity.PolylineEntity -> {
                val pts = ent.points
                for (i in 0 until pts.size - 1) {
                    val d = distToSegment(pt, pts[i], pts[i + 1]) * weight
                    if (d < bestScore) { bestScore = d; bestA = pts[i]; bestB = pts[i + 1]; bestId = ent.id }
                }
                if (ent.closed && pts.size >= 2) {
                    val d = distToSegment(pt, pts.last(), pts.first()) * weight
                    if (d < bestScore) { bestScore = d; bestA = pts.last(); bestB = pts.first(); bestId = ent.id }
                }
            }
            else -> Unit
        }
    }
    return if (bestA != null && bestB != null) SegmentHit(bestA!!, bestB!!, bestId) else null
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
    if (snapRadiusWorld <= 0f) return worldTap to false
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
    if (snapRadiusWorld <= 0f) return worldTap to false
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

private fun resolveMeasuredSegmentPath(seg: MeasuredSegmentRef, entities: List<DxfEntity>): List<Pt2D> {
    if (seg.entityId <= 0) return seg.pathPoints
    val ent = entities.firstOrNull { it.id == seg.entityId } ?: return seg.pathPoints
    return when (ent) {
        is DxfEntity.LineEntity -> listOf(ent.start, ent.end)
        is DxfEntity.PolylineEntity -> {
            if (ent.points.size < 2) seg.pathPoints
            else if (seg.isWholeCurve || seg.segIndex < 0) {
                buildWholePolylinePath(ent.points, ent.closed)
            } else if (seg.segIndex in 0 until ent.points.size - 1) {
                listOf(ent.points[seg.segIndex], ent.points[seg.segIndex + 1])
            } else if (ent.closed && seg.segIndex == ent.points.size - 1) {
                // 闭合轮廓的最后一段：末点 → 首点
                listOf(ent.points.last(), ent.points.first())
            } else {
                buildWholePolylinePath(ent.points, ent.closed)
            }
        }
        is DxfEntity.CircleEntity -> {
            val steps = 36
            (0..steps).map { i ->
                val rad = (2.0 * PI) * (i.toDouble() / steps.toDouble())
                Pt2D(
                    (ent.center.x + ent.radius * cos(rad)).toFloat(),
                    (ent.center.y + ent.radius * sin(rad)).toFloat()
                )
            }
        }
        is DxfEntity.ArcEntity -> {
            val sweepDeg = (ent.endAngleDeg - ent.startAngleDeg).let { diff ->
                val norm = diff % 360f
                if (norm <= 0f) norm + 360f else norm
            }
            val steps = 28
            (0..steps).map { i ->
                val deg = ent.startAngleDeg + sweepDeg * (i.toFloat() / steps.toFloat())
                val rad = Math.toRadians(deg.toDouble())
                Pt2D(
                    (ent.center.x + ent.radius * cos(rad)).toFloat(),
                    (ent.center.y + ent.radius * sin(rad)).toFloat()
                )
            }
        }
        is DxfEntity.TextEntity -> seg.pathPoints
    }
}

private fun findNearestSegment(
    worldPt: Pt2D,
    entities: List<DxfEntity>,
    maxDist: Float,
    wholeCurve: Boolean = false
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
                    // 先用逐段最近距离做命中判定；测量线长(wholeCurve=true)时按端点到端点整条线返回，
                    // 其余按段（等分/选边等场景）保持原行为。
                    var segIdx = -1
                    var minSegDist = Float.POSITIVE_INFINITY
                    for (i in 0 until ent.points.size - 1) {
                        val d = distToSegment(worldPt, ent.points[i], ent.points[i + 1])
                        if (d < minSegDist) { minSegDist = d; segIdx = i }
                    }
                    if (ent.closed) {
                        val d = distToSegment(worldPt, ent.points.last(), ent.points.first())
                        if (d < minSegDist) { minSegDist = d; segIdx = ent.points.size - 1 }
                    }
                    if (segIdx >= 0 && minSegDist < bestDist) {
                        bestDist = minSegDist
                        if (wholeCurve) {
                            // [测量整条] 端点到端点为一条完整的线：返回整条折线，长度=全长
                            bestRef = MeasuredSegmentRef(
                                entityId = ent.id,
                                segIndex = -1,
                                pathPoints = buildWholePolylinePath(ent.points, ent.closed),
                                length = polylineLength(ent.points, ent.closed),
                                labelPrefix = "线长 ",
                                isWholeCurve = true
                            )
                        } else {
                            val p1 = ent.points[segIdx]
                            val p2 = ent.points[(segIdx + 1) % ent.points.size]
                            bestRef = MeasuredSegmentRef(
                                entityId = ent.id,
                                segIndex = segIdx,
                                pathPoints = listOf(p1, p2),
                                length = hypot(p2.x - p1.x, p2.y - p1.y),
                                labelPrefix = "线长 ",
                                isWholeCurve = false
                            )
                        }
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
            label = String.format(Locale.US, "面积 %.2f %s²", displayArea, unitLabel),
            ownerPieceId = bestPoly.ownerPieceId ?: bestPoly.id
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
                    label = String.format(Locale.US, "面积 %.2f %s²", displayArea, unitLabel),
                    ownerPieceId = ent.ownerPieceId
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
    onDoubleTapDialogPrompt: (Pt2D) -> Unit,
    onSelectEntity: (Int, Int) -> Unit,
    selectedSegIndex: Int,
    showTexts: Boolean,
    showPieceColorFill: Boolean,
    pieceFillAlpha: Float,
    pieceFillColorMap: Map<Int, Color> = emptyMap(),
    showEndpoints: Boolean,
    showSeamAllowance: Boolean,
    seamStyleSwappedIds: Set<Int>,
    snapEnabled: Boolean,
    snapRadiusPx: Float,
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
    selectedPointIndices: Set<Int>,
    onTogglePointSelection: (Int) -> Unit,
    onTapAddControlPoint: (Pt2D, Float) -> Unit,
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
    pointToPointPts: List<Pt2D>,
    onPointToPointPicked: (Pt2D) -> Unit,
    onPieceDragStart: () -> Unit,
    onPieceDragDelta: (Float, Float) -> Unit,
    onPieceRotateDelta: (Float) -> Unit,
    snappedPoint: Pt2D?,
    fitCounter: Int,
    // 全码放码可见实体集合：null=全部显示；非null=只显示集合内的实体（网状图开关）
    gradedVisibleIds: Set<Int>? = null,
    // 裁片信息标签：裁片外轮廓id -> (名称[尺码] / 面料 / 面积|缝份) 三行文字
    pieceInfoLabels: Map<Int, List<String>> = emptyMap(),
    // 布纹线：裁片外轮廓id -> (起点, 终点) 世界坐标
    pieceGrainLines: Map<Int, Pair<Pt2D, Pt2D>> = emptyMap(),
    // 尺码分色显示（网状图开启时每个尺码一种颜色）
    gradeColoringEnabled: Boolean = false,
    // 放码模式激活（点放码/线放码）：onTap 拦截交给 onGradeTap
    gradeModeActive: Boolean = false,
    onGradeTap: (Pt2D) -> Unit = {},
    // 对称片拾取激活（选样片/点选对称轴）：onTap 拦截交给 onSymPickTap
    symPickActive: Boolean = false,
    onSymPickTap: (Pt2D, Float) -> Unit = { _, _ -> },
    // 线分割拾取激活（选裁片→点切割线）：onTap 拦截交给 onSplitPickTap
    splitPickActive: Boolean = false,
    onSplitPickTap: (Pt2D, Float) -> Unit = { _, _ -> },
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
    val latestSelectedPointIndices by rememberUpdatedState(selectedPointIndices)
    val latestActiveControlIdx by rememberUpdatedState(activeControlIdx)
    val latestAlignPickMode by rememberUpdatedState(alignPickMode)
    val latestTransformPivot by rememberUpdatedState(transformPivot)
    val latestSnapEnabled by rememberUpdatedState(snapEnabled)
    val latestSnapRadiusPx by rememberUpdatedState(snapRadiusPx)
    val latestOnSelectPieceByTap by rememberUpdatedState(onSelectPieceByTap)
    val latestOnSelectPiecePivotByTap by rememberUpdatedState(onSelectPiecePivotByTap)
    val latestOnSeamAllowanceTap by rememberUpdatedState(onSeamAllowanceTap)
    val latestOnDoubleTapDialogPrompt by rememberUpdatedState(onDoubleTapDialogPrompt)
    val latestOnEditDragStart by rememberUpdatedState(onEditDragStart)
    val latestOnEditControlSelect by rememberUpdatedState(onEditControlSelect)
    val latestOnEditControlMove by rememberUpdatedState(onEditControlMove)
    val latestOnEditEntityMoveDelta by rememberUpdatedState(onEditEntityMoveDelta)
    val latestOnToggleControlArcPoint by rememberUpdatedState(onToggleControlArcPoint)
    val latestOnTogglePointSelection by rememberUpdatedState(onTogglePointSelection)
    val latestOnTapAddControlPoint by rememberUpdatedState(onTapAddControlPoint)
    val latestOnTapRemoveControlPoint by rememberUpdatedState(onTapRemoveControlPoint)
    val latestOnAlignPointPicked by rememberUpdatedState(onAlignPointPicked)
    val latestOnPointToPointPicked by rememberUpdatedState(onPointToPointPicked)
    val latestOnPieceDragStart by rememberUpdatedState(onPieceDragStart)
    val latestOnPieceDragDelta by rememberUpdatedState(onPieceDragDelta)
    val latestOnPieceRotateDelta by rememberUpdatedState(onPieceRotateDelta)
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
    // 裁片信息文字（图3）：白字带深色描边，保证彩色填充上也清晰
    val pieceInfoPaint = remember {
        Paint().apply {
            isAntiAlias = true
            textSize = 26f
            color = android.graphics.Color.WHITE
            setShadowLayer(3f, 1f, 1f, android.graphics.Color.argb(160, 0, 0, 0))
        }
    }
    // 布纹线（双箭头）
    val grainLinePaint = remember {
        android.graphics.Paint().apply {
            isAntiAlias = true
            color = android.graphics.Color.parseColor("#F8FAFC")
            strokeWidth = 2.4f
            style = android.graphics.Paint.Style.STROKE
        }
    }

    // [需求1 + 速度优化] 洞线/内部线判定是 O(n²) 遍历，改为随 model 变化只算一次，
    // 绘制每帧用集合 O(1) 查表。holeLineIds=内部闭合实线（红色、镂空），
    // pieceOuterIds=真正独立裁片外轮廓（排除被更大裁片包住的内部线）。
    val holeLineIds: Set<Int> = remember(model) {
        val m = model ?: return@remember emptySet()
        computeHoleLineIds(m.entities)
    }
    val pieceOuterIds: Set<Int> = remember(model, holeLineIds) {
        val m = model ?: return@remember emptySet()
        m.entities.filterIsInstance<DxfEntity.PolylineEntity>()
            .filter { it.points.size >= 3 && isOuterSolidEntity(it) && it.id !in holeLineIds }
            .map { it.id }.toSet()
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

                    val isLineShapeSubMode = curTool == CanvasTool.POINT_LINE_TOOL &&
                        (curLineSubMode == LineToolSubMode.RECTANGLE ||
                            curLineSubMode == LineToolSubMode.CIRCLE ||
                            curLineSubMode == LineToolSubMode.POLYGON)

                    val isPieceShapeSubMode = curTool == CanvasTool.PIECE_TOOL &&
                        (curPieceSubMode == PieceToolSubMode.PIECE_RECTANGLE ||
                            curPieceSubMode == PieceToolSubMode.PIECE_CIRCLE ||
                            curPieceSubMode == PieceToolSubMode.PIECE_POLYGON)

                    if ((isLineShapeSubMode || isPieceShapeSubMode) && (curModel != null || isPieceShapeSubMode)) {
                        val entitiesList = curModel?.entities ?: emptyList()
                        val effectiveSnapPx = if (latestSnapEnabled) latestSnapRadiusPx * 4.4f else 0f
                        val snapRadiusWorld = effectiveSnapPx / max(latestScale, 1e-4f)
                        val rawStart = screenToWorld(down.position, latestScale, latestPan)
                        val pStart = if (isLineShapeSubMode && latestSnapEnabled) {
                            snapOntoEntityCurves(rawStart, entitiesList, snapRadiusWorld).first
                        } else {
                            rawStart
                        }

                        val startValid = if (isLineShapeSubMode) {
                            findContainingPieceAtPoint(pStart, entitiesList, 2.5f) != null
                        } else {
                            !isPointInsideAnyPieceOrSeam(pStart, entitiesList, 2.5f)
                        }

                        if (!startValid) {
                            latestOnShapeInvalidArea(isPieceShapeSubMode)
                        } else {
                            var pCur = pStart
                            val downPos = down.position
                            val touchSlop = viewConfiguration.touchSlop
                            var startedShapeDrag = false
                            var triggeredSecondFinger = false

                            do {
                                val event = awaitPointerEvent()
                                val pressedChanges = event.changes.filter { it.pressed }
                                if (pressedChanges.size >= 2 && !triggeredSecondFinger) {
                                    triggeredSecondFinger = true
                                    handledByMode = true
                                    val secondPt = screenToWorld(pressedChanges[1].position, latestScale, latestPan)
                                    val dirRef = if (hypot(pCur.x - pStart.x, pCur.y - pStart.y) > 1e-3f) pCur else secondPt
                                    latestOnShapeDragUpdate(null, null)
                                    latestOnShapeSecondFingerPrompt(pStart, dirRef)
                                    event.changes.forEach { it.consume() }
                                    break
                                }
                                val ch = pressedChanges.firstOrNull()
                                if (ch != null && !triggeredSecondFinger) {
                                    if (!startedShapeDrag && (ch.position - downPos).getDistance() > touchSlop) {
                                        startedShapeDrag = true
                                        handledByMode = true
                                    }
                                    if (startedShapeDrag) {
                                        val rawCur = screenToWorld(ch.position, latestScale, latestPan)
                                        pCur = if (isLineShapeSubMode && latestSnapEnabled) {
                                            snapOntoEntityCurves(rawCur, entitiesList, snapRadiusWorld).first
                                        } else {
                                            rawCur
                                        }
                                        latestOnShapeDragUpdate(pStart, pCur)
                                        ch.consume()
                                    }
                                }
                            } while (event.changes.any { it.pressed })

                            latestOnShapeDragUpdate(null, null)
                            if (!triggeredSecondFinger && startedShapeDrag) {
                                val distMoved = hypot(pCur.x - pStart.x, pCur.y - pStart.y)
                                val minMoveWorld = 10f / max(latestScale, 1e-4f)
                                if (distMoved >= minMoveWorld) {
                                    latestOnShapeDragCommit(pStart, pCur)
                                }
                            }
                        }
                    } else if (curTool == CanvasTool.POINT_LINE_TOOL && curLineSubMode == LineToolSubMode.MOVE_LINE && curModel != null && curSelectedId >= 0) {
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
                    } else if (curTool == CanvasTool.POINT_LINE_TOOL && curModel != null &&
                        (curLineSubMode == LineToolSubMode.SELECT_LINE || curLineSubMode == LineToolSubMode.MOVE_POINTS)
                    ) {
                        val selectedPoly = curModel.entities.firstOrNull {
                            it.id == curSelectedId && it is DxfEntity.PolylineEntity
                        } as? DxfEntity.PolylineEntity

                        if (selectedPoly != null && (curLineSubMode == LineToolSubMode.SELECT_LINE || curLineSubMode == LineToolSubMode.MOVE_POINTS)) {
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

                                val otherEntities = curModel.entities.filter { it.id != selectedPoly.id }
                                val snapRadiusWorld = if (latestSnapEnabled) (latestSnapRadiusPx * 4.4f) / max(latestScale, 1e-4f) else 0f

                                do {
                                    val event = awaitPointerEvent()
                                    if (event.changes.count { it.pressed } >= 2) break
                                    val ch = event.changes.firstOrNull()
                                    if (ch != null && ch.pressed) {
                                        val idx = latestActiveControlIdx
                                        if (idx != null) {
                                            val rawWorld = screenToWorld(ch.position, latestScale, latestPan)
                                            val targetWorld = if (latestSnapEnabled && snapRadiusWorld > 0f) {
                                                snapOntoEndpointsOnly(rawWorld, otherEntities, snapRadiusWorld).first
                                            } else {
                                                rawWorld
                                            }
                                            latestOnEditControlMove(idx, targetWorld)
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

                        if (effectiveGroup.isNotEmpty() && curPieceSubMode == PieceToolSubMode.ROTATE_PIECE) {
                            val downPos = down.position
                            val touchSlop = viewConfiguration.touchSlop
                            var startedRotateDrag = false
                            val pivotWorld = latestTransformPivot ?: computeGroupAnchor(curModel.entities, effectiveGroup)
                            var prevAngleRad = atan2((downWorld.y - pivotWorld.y).toDouble(), (downWorld.x - pivotWorld.x).toDouble())

                            do {
                                val event = awaitPointerEvent()
                                val pressed = event.changes.filter { it.pressed }
                                if (pressed.size >= 2) break
                                val ch = pressed.firstOrNull()
                                if (ch != null) {
                                    if (!startedRotateDrag && (ch.position - downPos).getDistance() > touchSlop) {
                                        startedRotateDrag = true
                                        handledByMode = true
                                        latestOnPieceDragStart()
                                    }
                                    if (startedRotateDrag) {
                                        val curWorld = screenToWorld(ch.position, latestScale, latestPan)
                                        val curAngleRad = atan2((curWorld.y - pivotWorld.y).toDouble(), (curWorld.x - pivotWorld.x).toDouble())
                                        var deltaDeg = Math.toDegrees(curAngleRad - prevAngleRad).toFloat()
                                        while (deltaDeg > 180f) deltaDeg -= 360f
                                        while (deltaDeg < -180f) deltaDeg += 360f
                                        if (abs(deltaDeg) > 1e-4f) {
                                            latestOnPieceRotateDelta(deltaDeg)
                                            prevAngleRad = curAngleRad
                                        }
                                        ch.consume()
                                    }
                                }
                            } while (event.changes.any { it.pressed })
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
                            var prevWorld = downWorld

                            do {
                                val event = awaitPointerEvent()
                                val pressed = event.changes.filter { it.pressed }
                                if (pressed.size >= 2) break
                                val ch = pressed.firstOrNull()
                                if (ch != null && (insideSelectedPiece || nearSelectedEdge)) {
                                    if (!startedSingleDrag && (ch.position - downPos).getDistance() > touchSlop) {
                                        startedSingleDrag = true
                                        handledByMode = true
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
            .pointerInput(model, scale, pan, activeTool, activePieceSubMode, activeLineSubMode, measureSubMode, divideSubMode, selectedPointIndices, showTexts, drawPoints, measureStart, measureEnd, measuredSegments, measuredAreas, showMeasuredLabels, alignPickMode, alignPts, pointToPointPts, lockedPieceGroupIds, activeDrawColor, activeLineThickness, snapEnabled, snapRadiusPx, symPickActive, splitPickActive) {
                detectTapGestures(
                    onDoubleTap = { tapPos ->
                        val currentModel = model
                        val rawWorldTap = screenToWorld(tapPos)

                        if (activeTool == CanvasTool.POINT_LINE_TOOL && activeLineSubMode == LineToolSubMode.SELECT_LINE && currentModel != null) {
                            val selectedPoly = currentModel.entities.firstOrNull {
                                it.id == selectedId && it is DxfEntity.PolylineEntity
                            } as? DxfEntity.PolylineEntity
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
                                    onToggleControlArcPoint(bestIdx)
                                    return@detectTapGestures
                                }
                            }
                        }

                        latestOnDoubleTapDialogPrompt(rawWorldTap)
                    },
                    onTap = { tapPos ->
                        val currentModel = model ?: return@detectTapGestures
                        val rawWorldTap = screenToWorld(tapPos)
                        val snapRadiusWorld = if (snapEnabled) (snapRadiusPx * 4.8f) / max(scale, 1e-4f) else 0f
                        val hitToleranceWorld = 24f / max(scale, 1e-4f)

                        // 放码模式：点放码（点选裁片控制点）/ 线放码（点选裁片边），拦截后续工具处理
                        if (gradeModeActive) {
                            onGradeTap(rawWorldTap)
                            return@detectTapGestures
                        }

                        // 对称片拾取：先点选样片，再点选一条线作为对称轴
                        if (symPickActive) {
                            onSymPickTap(rawWorldTap, 30f / max(scale, 1e-4f))
                            return@detectTapGestures
                        }

                        // 线分割拾取：先点选裁片，再点选一条线作为切割线，随后弹窗确认是否保留原片
                        if (splitPickActive) {
                            onSplitPickTap(rawWorldTap, 24f / max(scale, 1e-4f))
                            return@detectTapGestures
                        }

                        if (activeTool == CanvasTool.PIECE_TOOL) {
                            when {
                                alignPickMode -> {
                                    val (snapped, _) = if (snapEnabled) {
                                        snapOntoEntityCurves(rawWorldTap, currentModel.entities, snapRadiusWorld)
                                    } else {
                                        rawWorldTap to false
                                    }
                                    onAlignPointPicked(snapped)
                                }
                                activePieceSubMode == PieceToolSubMode.POINT_TO_POINT -> {
                                    val (snapped, _) = if (snapEnabled) {
                                        snapOntoEndpointsOnly(rawWorldTap, currentModel.entities, snapRadiusWorld)
                                    } else {
                                        rawWorldTap to false
                                    }
                                    onPointToPointPicked(snapped)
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

                        if (activeTool == CanvasTool.MEASURE) {
                            when (measureSubMode) {
                                MeasureSubMode.TWO_POINTS -> {
                                    val (snapped, hitSnap) = if (snapEnabled) {
                                        snapOntoEntityCurves(rawWorldTap, currentModel.entities, snapRadiusWorld)
                                    } else {
                                        rawWorldTap to false
                                    }
                                    onMeasurePoint(snapped, hitSnap)
                                }
                                MeasureSubMode.LINE -> {
                                    // [按段测量] 相邻两个端点之间就是一条整线：点中哪段测哪段（端点到端点）。
                                    // 上一版误改成整圈(wholeCurve=true)，按用户定义回退为按段。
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

                        if (activeTool == CanvasTool.POINT_LINE_TOOL) {
                            val selectedPoly = currentModel.entities.firstOrNull {
                                it.id == selectedId && it is DxfEntity.PolylineEntity
                            } as? DxfEntity.PolylineEntity

                            when (activeLineSubMode) {
                                LineToolSubMode.DIVIDE -> {
                                    when (latestDivideSubMode) {
                                        DivideSubMode.TWO_POINTS -> {
                                            val (snapped, hitSnap) = if (snapEnabled) {
                                                snapOntoEntityCurves(rawWorldTap, currentModel.entities, snapRadiusWorld)
                                            } else {
                                                rawWorldTap to false
                                            }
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
                                LineToolSubMode.POLYLINE -> {
                                    val (snapped, hitSnap) = if (snapEnabled) {
                                        snapOntoEntityCurves(rawWorldTap, currentModel.entities, snapRadiusWorld)
                                    } else {
                                        rawWorldTap to false
                                    }
                                    onDrawPoint(snapped, hitSnap)
                                    return@detectTapGestures
                                }
                                LineToolSubMode.ADD_BY_TAP -> {
                                    latestOnTapAddControlPoint(rawWorldTap, hitToleranceWorld)
                                    return@detectTapGestures
                                }
                                LineToolSubMode.REMOVE_BY_TAP -> {
                                    val removeRadiusWorld = 56f / max(scale, 1e-4f)
                                    latestOnTapRemoveControlPoint(rawWorldTap, removeRadiusWorld)
                                    return@detectTapGestures
                                }
                                LineToolSubMode.MOVE_POINTS -> {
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
                                LineToolSubMode.SELECT_LINE -> {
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
                                else -> Unit
                            }
                        }

                        var bestId = -1
                        var bestSegIdx = -1
                        var bestDist = hitToleranceWorld

                        for (ent in currentModel.entities) {
                            if (ent is DxfEntity.TextEntity && !showTexts) continue
                            var entSegIdx = -1
                            val d = when (ent) {
                                is DxfEntity.LineEntity -> distToSegment(rawWorldTap, ent.start, ent.end)
                                is DxfEntity.PolylineEntity -> {
                                    if (ent.points.size < 2) {
                                        Float.POSITIVE_INFINITY
                                    } else {
                                        var minSegDist = Float.POSITIVE_INFINITY
                                        for (i in 0 until ent.points.size - 1) {
                                            val sd = distToSegment(rawWorldTap, ent.points[i], ent.points[i + 1])
                                            if (sd < minSegDist) { minSegDist = sd; entSegIdx = i }
                                        }
                                        if (ent.closed) {
                                            val sd = distToSegment(rawWorldTap, ent.points.last(), ent.points.first())
                                            if (sd < minSegDist) { minSegDist = sd; entSegIdx = ent.points.size - 1 }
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
                                // [按段选线] 记录命中折线的段索引；非折线实体为 -1（整条）
                                bestSegIdx = if (ent is DxfEntity.PolylineEntity) entSegIdx else -1
                            }
                        }

                        onSelectEntity(bestId, bestSegIdx)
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

            // 缝份虚线上的角点：随后把周边实线对应顶点也补出端点，保证虚线/实线端点成对
            val seamCornerMarks: List<Pt2D> = if (showEndpoints) {
                currentModel.entities.filterIsInstance<DxfEntity.PolylineEntity>()
                    .filter { isSeamEntity(it) && it.points.size >= 3 }
                    .flatMap { pe -> cornerIndices(pe.points, pe.closed).map { pe.points[it] } }
            } else {
                emptyList()
            }
            // 网状图过滤：全码文件下只绘制可见集合内的实体（基准码或筛选尺码）
            fun entVisible(e: DxfEntity): Boolean = gradedVisibleIds?.contains(e.id) ?: true

            // 尺码分色：网状图开启时，每个尺码一种颜色，叠加显示时能区分各码裁片
            val gradeSizeColors: Map<String, Color> = if (gradeColoringEnabled && currentModel.sizeOrder.isNotEmpty()) {
                val pal = listOf(
                    Color(0xFF38BDF8), Color(0xFFF97316), Color(0xFF22C55E), Color(0xFFE879F9),
                    Color(0xFFFACC15), Color(0xFFEF4444), Color(0xFF818CF8), Color(0xFF2DD4BF),
                    Color(0xFFFB7185), Color(0xFFA3E635), Color(0xFFC084FC), Color(0xFF60A5FA)
                )
                currentModel.sizeOrder.mapIndexed { i, s -> s to pal[i % pal.size] }.toMap()
            } else {
                emptyMap()
            }
            if (showPieceColorFill) {
                for (ent in currentModel.entities) {
                    if (!entVisible(ent)) continue
                    // 需求1：用稳定的 pieceFillColorMap 取色（全码/单码一致），不再依赖遍历顺序递增索引。
                    val baseColor = pieceFillColorMap[ent.id] ?: continue
                    if (ent is DxfEntity.PolylineEntity && ent.points.size >= 3 && ent.id in pieceOuterIds) {
                        val fillColor = baseColor.copy(alpha = pieceFillAlpha)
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
                // 镂空：裁片内部的封闭实线（多边形 / 圆）视为“洞”，用背景色重绘挖空
                val bgColor = Color(0xFF0B1120)
                for (ent in currentModel.entities) {
                    if (!entVisible(ent)) continue
                    if (ent.id !in holeLineIds) continue
                    if (ent.layer == "PDF_IMPORT") continue // PDF 无镂空语义，内部线不挖空
                    when (ent) {
                        is DxfEntity.CircleEntity -> {
                            val c = worldToScreen(ent.center)
                            drawCircle(color = bgColor, radius = abs(ent.radius) * scale, center = c)
                        }
                        is DxfEntity.PolylineEntity -> {
                            val holePoly = cleanClosedPolygonVertices(ent.points)
                            if (holePoly.size < 3) continue
                            val holePath = Path()
                            val hFirst = worldToScreen(holePoly.first())
                            holePath.moveTo(hFirst.x, hFirst.y)
                            for (i in 1 until holePoly.size) {
                                val sp = worldToScreen(holePoly[i])
                                holePath.lineTo(sp.x, sp.y)
                            }
                            holePath.close()
                            drawPath(path = holePath, color = bgColor)
                        }
                        else -> Unit
                    }
                }
            }

            for (ent in currentModel.entities) {
                if (!entVisible(ent)) continue
                if (!showSeamAllowance && isSeamEntity(ent)) continue
                // [需求2] 布纹线不作为实线绘制：原纸版布纹层(5/7/GRAIN/布纹)的实体线不画，
                // 仅在下方 pieceGrainLines 里以白色双箭头显示，避免同一条线既是实线又是布纹。
                if (ent is DxfEntity.LineEntity && isGrainLayerName(ent.layer)) continue
                val isSelected = ent.id == selectedId || (activeTool == CanvasTool.PIECE_TOOL && ent.id in activePieceIds)
                val customColor = ent.colorArgb?.let { Color(it) }
                // PDF 导入线无镂空语义：即使几何上被判为洞线，也不强制红色/实线，
                // 内部线按普通线显示，避免“内部线生成红色裁片”（截图问题1）。
                val isHoleLine = ent.id in holeLineIds && ent.layer != "PDF_IMPORT"

                // 尺码分色：实体属于放码组时按所属尺码着色（优先级低于选中/镂空线）
                val sizeColorOf = currentModel.gradedIdMeta[ent.id]?.let { gradeSizeColors[it.size] }
                // [缝份线统一橙色] 缝份线（外框虚线/内部缝份）统一显示橙色，便于与净样实线区分；
                // 选中裁片时也保持橙色（不被选中黄色覆盖），满足"选中后也是橙色"的要求。
                // 优先级：镂空红 > 缝份橙 > 选中黄 > 尺码色 > 自定义色 > 默认蓝。
                val isSeamVisual = isSeamEntity(ent) || ent.layer.startsWith("PIECE_SEAM")
                val isSymAxis = ent.layer == "SYM_AXIS_DASH" || ent.layer.startsWith("SYM_AXIS")
                val strokeColor = when {
                    isSymAxis -> Color(0xFF22C55E) // [对称轴线] 固定绿色虚线，不受选中/尺码/缝份覆盖
                    isHoleLine -> Color(0xFFEF4444) // 镂空线固定红色，不可改色
                    isSeamVisual -> Color(0xFFFF8A3D) // 缝份线统一橙色（选中时也保持）
                    isSelected -> Color(0xFFFACC15)
                    sizeColorOf != null -> sizeColorOf
                    customColor != null -> customColor
                    else -> Color(0xFF38BDF8)
                }
                val baseW = ent.strokeWidthPx ?: if (customColor != null) 3.2f else 2.2f
                val strokeWidth = if (isSelected) max(baseW + 1.8f, 4.5f) else baseW
                val styleFlipped = ent.id in seamStyleSwappedIds
                val effectiveStyle = when {
                    isHoleLine -> PolylineLineStyle.SOLID // 镂空线固定实线
                    styleFlipped && isSeamEntity(ent) -> PolylineLineStyle.SOLID
                    styleFlipped -> PolylineLineStyle.DASHED
                    isSeamEntity(ent) -> PolylineLineStyle.DASHED
                    else -> ent.lineStyle
                }
                val fallbackDash: PathEffect? = if (isHoleLine) {
                    null // 镂空洞线强制实线，不能有虚线效果
                } else if (isSymAxis) {
                    dashedEffect // [对称轴线] 强制虚线（即使有自定义绿色）
                } else if (styleFlipped) {
                    if (effectiveStyle == PolylineLineStyle.DASHED) dashedEffect else null
                } else if (ent.isInternal && (customColor == null || isSelected)) dashedEffect else null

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
                        style = effectiveStyle,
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
                            style = effectiveStyle,
                            strokeColor = strokeColor,
                            strokeWidth = strokeWidth,
                            dashedEffect = dashedEffect
                        )
                        if (showEndpoints) {
                            val worldPts = ent.points
                            val marks = ArrayList<Pt2D>()
                            cornerIndices(worldPts, ent.closed).forEach { idx -> marks.add(worldPts[idx]) }
                            if (!isSeamEntity(ent) && seamCornerMarks.isNotEmpty()) {
                                // 虚线缝份有端点(角)处，周边实线同位置也补出端点
                                val ownTol = max(polyDiagonal(worldPts) * 0.06f, 1e-4f)
                                for (mk in seamCornerMarks) {
                                    val near = worldPts.minByOrNull { hypot(it.x - mk.x, it.y - mk.y) } ?: continue
                                    if (hypot(near.x - mk.x, near.y - mk.y) <= ownTol &&
                                        marks.none { hypot(it.x - near.x, it.y - near.y) <= ownTol * 0.5f }) {
                                        marks.add(near)
                                    }
                                }
                            }
                            marks.forEach { mp ->
                                val ep = worldToScreen(mp)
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
                    if (ent.id == selectedId && activeTool == CanvasTool.POINT_LINE_TOOL &&
                        (activeLineSubMode == LineToolSubMode.SELECT_LINE ||
                            activeLineSubMode == LineToolSubMode.MOVE_POINTS ||
                            activeLineSubMode == LineToolSubMode.ADD_BY_TAP ||
                            activeLineSubMode == LineToolSubMode.REMOVE_BY_TAP)
                    ) {
                        val handles = if (ent.controlPoints.isNotEmpty()) ent.controlPoints else ent.points
                        // [按段选线] SELECT_LINE 且命中某段时，只高亮该段两端点（相邻两端点=一条整线），
                        // 不再把整圈所有控制点都点亮。其它子模式(移点/加点/删点)仍需全部控制点。
                        // 闭合折线的最后一段(末点→首点)索引 = size-1，也纳入。
                        val lastSegOk = ent.closed && selectedSegIndex == ent.points.size - 1
                        val onlySeg = activeLineSubMode == LineToolSubMode.SELECT_LINE &&
                            (selectedSegIndex in 0 until ent.points.size - 1 || lastSegOk)
                        if (onlySeg) {
                            val s1 = worldToScreen(ent.points[selectedSegIndex])
                            val s2 = worldToScreen(ent.points[(selectedSegIndex + 1) % ent.points.size])
                            for (sp in listOf(s1, s2)) {
                                drawCircle(color = Color(0xFFFACC15), radius = 13f, center = sp)
                                drawCircle(color = Color(0xFFE5E7EB), radius = 5f, center = sp)
                            }
                        } else handles.forEachIndexed { idx, hp ->
                            val sp = worldToScreen(hp)
                            val isMultiChosen = activeLineSubMode == LineToolSubMode.MOVE_POINTS && idx in selectedPointIndices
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
                                color = Color(0xFFE5E7EB),
                                radius = if (isAct) 6.5f else 5f,
                                center = sp
                            )
                        }
                    }
                } else if (ent is DxfEntity.CircleEntity) {
                    val c = worldToScreen(ent.center)
                    val rPx = max(ent.radius * scale, 1.5f)
                    val circleEffect = if (effectiveStyle == PolylineLineStyle.DASHED) dashedEffect else fallbackDash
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
                    // 原纸版自带标注（NM、#序号、SIZE/Piece Name、0.80 等）不在画布显示，
                    // 只显示用户手动输入/编辑/复制的文字（userText=true）。与 PDF 导出口径一致。
                    val showThisText = showTexts && (ent.userText || !isDxfMetaAnnotationText(ent.text))
                    if (showThisText) {
                        val posPx = worldToScreen(ent.position)
                        // 字号 = 实体字高(世界单位) × 当前缩放，并夹逼到合理区间：
                        // 上限 120px 防止 DXF 导入的超长文字/巨大字高撑爆成重叠一团；
                        // 下限 15px 保证 1CM 字高在小缩放下依然清晰可读（恢复原版观感）。
                        val sizePx = if (ent.height > 1e-4f) {
                            (ent.height * scale).coerceIn(15f, 120f)
                        } else {
                            30f
                        }
                        val linesOfText = ent.text.split("\n")
                        fixedTextPaint.textSize = sizePx
                        fixedTextPaint.color = when {
                            isSelected -> android.graphics.Color.parseColor("#FFFFFF")
                            else -> ent.colorArgb ?: android.graphics.Color.parseColor("#FDE68A")
                        }
                        val lineGap = sizePx * 1.28f
                        val rot = ent.rotationDeg
                        val rotText = abs(rot) > 0.01f
                        if (rotText) {
                            nativeCanvas.save()
                            nativeCanvas.rotate(rot, posPx.x, posPx.y)
                        }
                        linesOfText.forEachIndexed { idx, line ->
                            nativeCanvas.drawText(line, posPx.x, posPx.y + idx * lineGap, fixedTextPaint)
                        }
                        if (rotText) nativeCanvas.restore()

                        if (isSelected) {
                            val oldStyle = fixedTextPaint.style
                            val oldW = fixedTextPaint.strokeWidth
                            fixedTextPaint.style = android.graphics.Paint.Style.STROKE
                            fixedTextPaint.strokeWidth = 2.2f
                            fixedTextPaint.color = android.graphics.Color.parseColor("#38BDF8")
                            var maxW = 0f
                            linesOfText.forEach { maxW = max(maxW, fixedTextPaint.measureText(it)) }
                            val boxH = sizePx * 1.25f * linesOfText.size
                            nativeCanvas.drawRect(
                                posPx.x - 8f,
                                posPx.y - sizePx * 1.05f,
                                posPx.x + maxW + 8f,
                                posPx.y - sizePx * 1.05f + boxH + 6f,
                                fixedTextPaint
                            )
                            fixedTextPaint.style = oldStyle
                            fixedTextPaint.strokeWidth = oldW
                        }
                    }
                }
            }

            // ===== 裁片信息显示（图3样式）：裁片名[尺码] / 面料 / 面积cm²|缝mm =====
            if (pieceInfoLabels.isNotEmpty()) {
                for (ent in currentModel.entities) {
                    if (ent !is DxfEntity.PolylineEntity) continue
                    val lines3 = pieceInfoLabels[ent.id] ?: continue
                    if (lines3.isEmpty()) continue
                    val cleanPts = cleanClosedPolygonVertices(ent.points)
                    if (cleanPts.size < 3) continue
                    // 文字跟随布纹线：有识别/手动布纹线时锚定在布纹线中点，否则用裁片质心
                    val grainInfo = pieceGrainLines[ent.id]
                    val c = if (grainInfo != null) {
                        Pt2D(
                            (grainInfo.first.x + grainInfo.second.x) * 0.5f,
                            (grainInfo.first.y + grainInfo.second.y) * 0.5f
                        )
                    } else {
                        polygonCentroid(cleanPts)
                    }
                    val sp = worldToScreen(c)
                    pieceInfoPaint.textSize = (26f / scale).coerceIn(14f, 34f)
                    val lineGap = pieceInfoPaint.textSize * 1.3f
                    lines3.forEachIndexed { idx, line ->
                        val w = pieceInfoPaint.measureText(line)
                        nativeCanvas.drawText(line, sp.x - w * 0.5f, sp.y + idx * lineGap - lineGap, pieceInfoPaint)
                    }
                }
            }

            // ===== 布纹线（双端箭头，白色）=====
            if (pieceGrainLines.isNotEmpty()) {
                for (ent in currentModel.entities) {
                    if (ent !is DxfEntity.PolylineEntity) continue
                    val grain = pieceGrainLines[ent.id] ?: continue
                    val s1 = worldToScreen(grain.first)
                    val s2 = worldToScreen(grain.second)
                    nativeCanvas.drawLine(s1.x, s1.y, s2.x, s2.y, grainLinePaint)
                    // 两端箭头
                    val ang = atan2(s2.y - s1.y, s2.x - s1.x)
                    val arrLen = 10f
                    listOf(s1 to (ang + PI.toFloat()), s2 to ang).forEach { (tip, dir) ->
                        val wx = cos(dir + 0.45f) * arrLen
                        val wy = sin(dir + 0.45f) * arrLen
                        val wx2 = cos(dir - 0.45f) * arrLen
                        val wy2 = sin(dir - 0.45f) * arrLen
                        nativeCanvas.drawLine(tip.x, tip.y, tip.x + wx, tip.y + wy, grainLinePaint)
                        nativeCanvas.drawLine(tip.x, tip.y, tip.x + wx2, tip.y + wy2, grainLinePaint)
                    }
                }
            }

            if (shapeDragStart != null && shapeDragCurrent != null) {
                val p1 = shapeDragStart
                val p2 = shapeDragCurrent
                val isLineShape = activeTool == CanvasTool.POINT_LINE_TOOL &&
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

            if (activeTool == CanvasTool.PIECE_TOOL && pointToPointPts.isNotEmpty()) {
                pointToPointPts.forEachIndexed { idx, ppt ->
                    val sp = worldToScreen(ppt)
                    val ptColor = if (idx == 0) Color(0xFF38BDF8) else Color(0xFF34D399)
                    drawCircle(color = ptColor, radius = 12f, center = sp)
                    drawCircle(color = Color.White, radius = 12f, center = sp, style = Stroke(width = 2.5f))
                    nativeCanvas.drawText(if (idx == 0) "起点" else "目标", sp.x + 14f, sp.y - 10f, measureLabelPaint)
                }
            }

            if (showMeasuredLabels) {
                measuredAreas.forEach { areaRef ->
                    val liveOwnerPoly = areaRef.ownerPieceId?.let { oid ->
                        currentModel.entities.firstOrNull {
                            it.id == oid && it is DxfEntity.PolylineEntity && it.points.size >= 3
                        } as? DxfEntity.PolylineEntity
                    }
                    val drawPolyPts = liveOwnerPoly?.points ?: areaRef.polygonPoints
                    if (drawPolyPts.size >= 3) {
                        val polyPath = Path()
                        val firstScr = worldToScreen(drawPolyPts.first())
                        polyPath.moveTo(firstScr.x, firstScr.y)
                        for (i in 1 until drawPolyPts.size) {
                            val sp = worldToScreen(drawPolyPts[i])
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
                        val centerScr = worldToScreen(polygonCentroid(drawPolyPts))
                        nativeCanvas.drawText(
                            areaRef.label,
                            centerScr.x - 36f,
                            centerScr.y,
                            areaLabelPaint
                        )
                    }
                }

                measuredSegments.forEach { seg ->
                    val livePts = resolveMeasuredSegmentPath(seg, currentModel.entities)
                    if (livePts.size >= 2) {
                        val path = Path()
                        val firstScr = worldToScreen(livePts.first())
                        path.moveTo(firstScr.x, firstScr.y)
                        for (i in 1 until livePts.size) {
                            val sp = worldToScreen(livePts[i])
                            path.lineTo(sp.x, sp.y)
                        }
                        drawPath(
                            path = path,
                            color = Color(0xFF34D399),
                            style = Stroke(width = 5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )
                        val midIdx = livePts.size / 2
                        val labelAnchor = worldToScreen(livePts[midIdx])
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
                if (activeTool == CanvasTool.POINT_LINE_TOOL && activeLineSubMode == LineToolSubMode.POLYLINE && drawPoints.size >= 2) {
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
            disabledContentColor = Color(0xFF94A3B8)
        ),
        modifier = Modifier
            .width(54.dp)
            .height(25.dp)
    ) {
        Text(
            text = label,
            fontSize = 10.sp,
            maxLines = 1,
            softWrap = false
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BottomActionChip(
    label: String,
    active: Boolean,
    activeColor: Color,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onDoubleClick: (() -> Unit)? = null
) {
    val bgColor = when {
        !enabled -> Color(0x881E293B)
        active -> activeColor
        else -> Color(0xCC1E293B)
    }
    val textColor = if (enabled) Color.White else Color(0xFF94A3B8)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .height(42.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(bgColor)
            .combinedClickable(
                enabled = enabled,
                onClick = onClick,
                onDoubleClick = onDoubleClick
            )
            .padding(horizontal = 4.dp, vertical = 4.dp)
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            color = textColor,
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
                    // [按段选线] 点线工具选线时记录点中的折线段索引：-1=整条/非折线，>=0=points 的第几段。
                    // 用户定义：相邻两个端点之间就是一条整线，选/复制/测都以这段为单位。
                    var selectedSegIndex by remember { mutableIntStateOf(-1) }
                    var selectedOuterPieceIds by remember { mutableStateOf<Set<Int>>(emptySet()) }
                    var lockedPieceGroupIds by remember { mutableStateOf<Set<Int>>(emptySet()) }
                    var activePieceSubMode by remember { mutableStateOf(PieceToolSubMode.SELECT_PIECE) }
                    var allInitialEntities by remember { mutableStateOf<Map<Int, DxfEntity>>(emptyMap()) }
                    var fitCounter by remember { mutableIntStateOf(0) }
                    var statusText by remember { mutableStateOf("请选择 DXF 文件（Gerber ZIP 暂不可用）") }
                    var currentUnit by remember { mutableStateOf(LengthUnit.MM) }
                    var pendingOpenUnit by remember { mutableStateOf(LengthUnit.MM) }
                    // 导入范围：false=只导入基准码一套（默认，手机流畅）；true=导入全部码（可用网状图）
                    var pendingImportFull by remember { mutableStateOf(false) }
                    // 本次待打开的是 PDF：PDF 无全码概念、打开分支不使用 importFull，
                    // 故弹窗对 PDF 隐藏“导入范围”一项，只保留必要的“导入单位”。
                    var pendingIsPdf by remember { mutableStateOf(false) }
                    var detectedUnitNote by remember { mutableStateOf("") }
                    var showUnitPickerDialog by remember { mutableStateOf(false) }
                    var pendingUri by remember { mutableStateOf<Uri?>(null) }
                    // 缓存已读取的文件字节：prepareOpenUri 读入一次，openFileWithUnit 直接复用，
                    // 避免同一文件被 readAllBytes 读两次（大 DXF 上这是实打实的耗时）。
                    var pendingBytes by remember { mutableStateOf<ByteArray?>(null) }
                    var saveAsMenuExpanded by remember { mutableStateOf(false) }
                    var openMenuExpanded by remember { mutableStateOf(false) }
                    // 打开下拉：false=打开(替换当前文件)，true=插入(把新文件实体追加到当前文件)
                    var pendingIsInsert by remember { mutableStateOf(false) }

                    var showControlCountDialog by remember { mutableStateOf(false) }
                    var controlCountInput by remember { mutableStateOf("") }
                    var selectedPointIndices by remember { mutableStateOf<Set<Int>>(emptySet()) }

                    var showPieceMoveDialog by remember { mutableStateOf(false) }
                    var pieceMoveXInput by remember { mutableStateOf("") }
                    var pieceMoveYInput by remember { mutableStateOf("") }
                    var pieceMoveDistInput by remember { mutableStateOf("") }
                    var pieceMoveDir by remember { mutableStateOf(MoveDirection4.RIGHT) }

                    var showPieceRotateDialog by remember { mutableStateOf(false) }
                    var showPieceFlipDialog by remember { mutableStateOf(false) }
                    // 线分割：两阶段点选（先点裁片，再点切割线），随后弹窗确认保留原片
                    var showLineSplitDialog by remember { mutableStateOf(false) }
                    var splitStage by remember { mutableIntStateOf(0) } // 0=空闲 1=点选裁片 2=点选切割线
                    var splitCutEntId by remember { mutableStateOf<Int?>(null) } // 用户点选的切割线实体 id

                    // 对称片交互：0=空闲 1=点选样片 2=点选一条线作为对称轴（取该线两端点）
                    var symStage by remember { mutableIntStateOf(0) }
                    var symPieceIds by remember { mutableStateOf<Set<Int>>(emptySet()) }
                    var symAxisStart by remember { mutableStateOf<Pt2D?>(null) }
                    var symAxisEnd by remember { mutableStateOf<Pt2D?>(null) }
                    // 对称轴实体 id：完成后把这条线改成虚线（对称轴线约定为虚线）
                    var symAxisEntId by remember { mutableStateOf<Int?>(null) }
                    // 对称镜像出的外轮廓 id：这些片不重复画布纹线（一个对称裁片只保留一条布纹线）
                    var symMirrorOuterIds by remember { mutableStateOf<Set<Int>>(emptySet()) }

                    // 创样片子菜单（把矩形/圆/多边形收纳进来）
                    var showCreatePieceMenu by remember { mutableStateOf(false) }

                    var seamAllowanceMm by remember { mutableFloatStateOf(10f) }
                    // 单边缝份选点记忆：记录最近一次命中的裁片与边序号，
                    // 弹窗确定时优先按单边应用（旧版确定后无条件走四周，导致单边用不了）
                    var seamPickPieceId by remember { mutableStateOf(-1) }
                    var seamPickEdgeIdx by remember { mutableStateOf(-1) }
                    var pieceEdgeSeamsMm by remember { mutableStateOf<Map<Int, List<Float>>>(emptyMap()) }
                    val seamSwapUndo = remember { mutableMapOf<Int, SeamSwapRoleSnap>() }
                    val seamSwapEdgeUndo = remember { mutableMapOf<Int, List<Float>>() }
                    // 线型互换（DXF 导入的虚线 <-> 实线）已生效的实体 id：点一次互换，再点换回
                    var seamStyleSwappedIds by remember { mutableStateOf<Set<Int>>(emptySet()) }
                    // 实线轮廓被改动后待重算缝份的裁片 id
                    var seamDirtyPieceIds by remember { mutableStateOf<Set<Int>>(emptySet()) }
                    // 缝份显示开关：默认显示；隐藏后不绘制，但仍参与计算与另存
                    var showSeamAllowance by remember { mutableStateOf(true) }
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
                    var shapePerimeterInput by remember { mutableStateOf("") }
                    var shapeSidesInput by remember { mutableStateOf("6") }

                    var showDrawDimensionDialog by remember { mutableStateOf(false) }
                    var drawLengthInput by remember { mutableStateOf("") }
                    var drawDxInput by remember { mutableStateOf("") }
                    var drawDyInput by remember { mutableStateOf("") }
                    var pendingPolylineStartA by remember { mutableStateOf<Pt2D?>(null) }
                    var pendingPolylineStartB by remember { mutableStateOf<Pt2D?>(null) }
                    var pendingPolylineDist by remember { mutableStateOf<Float?>(null) }

                    // [复制弹窗] 点「复制线/复制裁片」后弹窗输入偏移与份数；mode=LINE/PIECE
                    var showCopyDialog by remember { mutableStateOf(false) }
                    var copyDialogMode by remember { mutableStateOf("PIECE") }
                    var copyDxInput by remember { mutableStateOf("") }
                    var copyDyInput by remember { mutableStateOf("") }
                    var copyCountInput by remember { mutableStateOf("1") }

                    var showAddPointDimDialog by remember { mutableStateOf(false) }
                    var addPointDistInput by remember { mutableStateOf("") }
                    var pendingAddPointDist by remember { mutableStateOf<Float?>(null) }
                    var pendingAddPointEndpoint by remember { mutableStateOf<Pt2D?>(null) }

                    var showInputTextDialog by remember { mutableStateOf(false) }
                    var textInputContent by remember { mutableStateOf("") }
                    var pendingTextAnchor by remember { mutableStateOf<Pt2D?>(null) }
                    var pendingTextPieceId by remember { mutableIntStateOf(-1) }
                    var editingTextId by remember { mutableIntStateOf(-1) }
                    var showTextPropDialog by remember { mutableStateOf(false) }
                    var propTextId by remember { mutableIntStateOf(-1) }
                    var propTextColorPreset by remember { mutableStateOf(DrawColorPreset.YELLOW) }
                    var propTextHeightInput by remember { mutableStateOf("") }
                    var propTextRotInput by remember { mutableStateOf("") }
                    var propTextContentInput by remember { mutableStateOf("") }
                    // 文字移动：>=0 时下一次点画布把该文字放到点击位置
                    var pendingTextMoveId by remember { mutableIntStateOf(-1) }

                    var divideSubMode by remember { mutableStateOf(DivideSubMode.ON_LINE) }
                    var divideTwoPtStart by remember { mutableStateOf<Pt2D?>(null) }
                    var pendingDivideTwoPtEnd by remember { mutableStateOf<Pt2D?>(null) }
                    var showDivideDialog by remember { mutableStateOf(false) }
                    var divideCountInput by remember { mutableStateOf("2") }
                    var pendingDivideSegment by remember { mutableStateOf<MeasuredSegmentRef?>(null) }
                    var dividedMarkers by remember { mutableStateOf<List<DividedLineMarker>>(emptyList()) }
                    var nextDivideId by remember { mutableIntStateOf(1) }

                    var showTexts by remember { mutableStateOf(false) }
                    var showPieceColorFill by remember { mutableStateOf(false) }
                    var pieceFillAlpha by remember { mutableFloatStateOf(0.40f) }
                    var showFillAlphaDialog by remember { mutableStateOf(false) }
                    // 填色模式：0=按裁片(每个裁片不同色) 1=按面料(同一种面料同色)
                    var pieceFillMode by remember { mutableIntStateOf(0) }
                    var showEndpoints by remember { mutableStateOf(true) }
                    var snapEnabled by remember { mutableStateOf(true) }
                    var snapRadiusValue by remember { mutableIntStateOf(10) }
                    var showSnapDialog by remember { mutableStateOf(false) }

                    // ===== 全码放码 / 网状图 =====
                    // 网状图显隐：关闭=只显示基准码；打开=按筛选叠加显示多个尺码
                    var showGradedMesh by remember { mutableStateOf(false) }
                    // 网状图尺码筛选：0=全部 1=最小码 2=基准码 3=最大码（点击循环切换）
                    var meshSizeMode by remember { mutableIntStateOf(0) }
                    // 网状图作用范围：false=全部裁片 true=仅选中裁片
                    var meshScopeSelectedOnly by remember { mutableStateOf(false) }
                    // 基准码选择（默认取尺码表中间码，有 M 用 M）
                    var gradedBaseSize by remember { mutableStateOf<String?>(null) }
                    // 导入范围标记：当前 model 是否只含基准码（用于运行时"载入全码"切换，避免重选文件）
                    var importedBaseOnly by remember { mutableStateOf(false) }

                    // ===== 放码工具 =====
                    var showGradePanel by remember { mutableStateOf(false) }
                    var gradePointMode by remember { mutableStateOf(false) }
                    var gradeLineMode by remember { mutableStateOf(false) }
                    var gradeTargetPieceId by remember { mutableIntStateOf(-1) }
                    var gradeTargetPointIdx by remember { mutableIntStateOf(-1) }
                    var gradeTargetSegment by remember { mutableStateOf<Pair<Int, Int>?>(null) } // (polyId, segIdx)
                    var showGradePointDialog by remember { mutableStateOf(false) }
                    var showGradeLineDialog by remember { mutableStateOf(false) }
                    var gradeSizeInputs by remember { mutableStateOf<Map<String, Pair<String, String>>>(emptyMap()) }
                    // 一键等差填充：输入相邻码 X/Y 步长，按尺码序号相对基准码自动填满所有码
                    var gradeStepXInput by remember { mutableStateOf("0.5") }
                    var gradeStepYInput by remember { mutableStateOf("0") }

                    // ===== 裁片信息（名称/尺码/面料/数量/布纹线）=====
                    var showPieceInfo by remember { mutableStateOf(true) }
                    var pieceInfoMap by remember { mutableStateOf<Map<Int, PieceInfo>>(emptyMap()) }
                    var showPieceInfoDialog by remember { mutableStateOf(false) }
                    var editPieceInfoId by remember { mutableIntStateOf(-1) }
                    var editPieceName by remember { mutableStateOf("") }
                    var editPieceSize by remember { mutableStateOf("") }
                    var editPieceFabric by remember { mutableStateOf("") }
                    var editPieceQty by remember { mutableStateOf("1") }
                    var editPiecePairFlip by remember { mutableStateOf(false) }
                    var editPiecePairCount by remember { mutableStateOf("2") }
                    var editPieceGrainMode by remember { mutableIntStateOf(0) } // 0=原纸版 1=水平 2=垂直 3=手动（与 PieceInfo/绘制一致）
                    var editPieceGrainAngle by remember { mutableStateOf("0") }

                    // 基准码（导入时已设，这里兜底重算）
                    val effectiveBaseSize = remember(model, gradedBaseSize) {
                        gradedBaseSize
                            ?: model?.detectedBaseSize
                            ?: model?.sizeOrder?.takeIf { it.isNotEmpty() }?.let {
                                if ("M" in it) "M" else it[it.size / 2]
                            }
                    }

                    // 裁片外轮廓集合（onCreate 作用域）：供下方 pieceInfoLabels/pieceGrainLines/
                    // pieceFillColorMap 三处 O(1) 查表，避免对 PDF 数千条线逐条 isPieceOuter 的 O(n²) 卡顿。
                    // 注意：PatternCanvas 内另有一份同名局部值，两者作用域独立，互不影响。
                    val holeLineIds: Set<Int> = remember(model) {
                        val m = model ?: return@remember emptySet()
                        computeHoleLineIds(m.entities)
                    }
                    val pieceOuterIds: Set<Int> = remember(model, holeLineIds) {
                        val m = model ?: return@remember emptySet()
                        m.entities.filterIsInstance<DxfEntity.PolylineEntity>()
                            .filter { it.points.size >= 3 && isOuterSolidEntity(it) && it.id !in holeLineIds }
                            .map { it.id }.toSet()
                    }

                    // 网状图可见实体集合：
                    //  - 无放码结构 → null（全部显示，行为与旧版一致）
                    //  - 网状图关 → 只显示基准码那套实体（图2干净裁片效果）
                    //  - 网状图开 → 按 meshSizeMode 筛选：全部/最小/基准/最大码；范围可全部裁片或仅选中裁片
                    val gradedVisibleIds: Set<Int>? = remember(
                        model, showGradedMesh, meshSizeMode, meshScopeSelectedOnly,
                        selectedOuterPieceIds, effectiveBaseSize
                    ) {
                        val m = model ?: return@remember null
                        if (m.gradedGroups.isEmpty()) return@remember null
                        val base = effectiveBaseSize ?: return@remember null
                        val sizes = m.sizeOrder
                        if (sizes.isEmpty()) return@remember null
                        val minS = sizes.first()
                        val maxS = sizes.last()
                        val wanted: (String) -> Boolean = when (meshSizeMode) {
                            // 1 = 最小码/基准码/最大码 三个码同屏显示
                            1 -> { s -> s == minS || s == base || s == maxS }
                            else -> { _ -> true }
                        }
                        val selectedBases = if (meshScopeSelectedOnly && selectedOuterPieceIds.isNotEmpty()) {
                            selectedOuterPieceIds.mapNotNull { pid -> m.gradedIdMeta[pid]?.baseName }.toSet()
                        } else {
                            emptySet()
                        }
                        val visible = mutableSetOf<Int>()
                        for (g in m.gradedGroups) {
                            if (selectedBases.isNotEmpty() && g.baseName !in selectedBases) continue
                            for ((size, ids) in g.sizeEntityIds) {
                                if (!showGradedMesh) {
                                    if (size == base) visible.addAll(ids)
                                } else {
                                    if (wanted(size)) visible.addAll(ids)
                                }
                            }
                        }
                        // 非放码实体（顶层文字等）始终可见，并入集合
                        m.entities.forEach { if (it.id !in m.gradedIdMeta) visible.add(it.id) }
                        visible.toSet()
                    }

                    // 裁片片数统计：全部按「实片数」口径。
                    //  - 每片实片数 = Quantity × (勾选"1对X翻转" ? pairCount : 1)；左右片各算 1 片。
                    //  - 例：数量1 + 1对X翻转(X=2) → 2片。
                    //  - 分面料 = 按原纸版 Material 分组，各自累加实片数（如 A料19 B料2 C料10 J料9）。
                    //  - 放码多码同屏时同一 baseName 只统计一次，避免网状图把不同尺码重复计片。
                    val pieceCountSummary: String = remember(
                        model, pieceInfoMap, gradedVisibleIds
                    ) {
                        val m = model
                        if (m == null || pieceInfoMap.isEmpty()) "" else {
                            val idSet = gradedVisibleIds
                            val countedBases = HashSet<String>()
                            var totalPieces = 0
                            val byFabric = LinkedHashMap<String, Int>()
                            // 遍历 pieceInfoMap（键即外轮廓 id，已经是合法裁片）
                            for ((oid, info) in pieceInfoMap) {
                                if (idSet != null && oid !in idSet) continue
                                val ref = m.gradedIdMeta[oid]
                                if (ref != null) {
                                    // 放码片：同一 baseName 只统计一次（网状图多码同屏不重复计）
                                    if (!countedBases.add(ref.baseName)) continue
                                }
                                // 实片数口径：数量 × (1对X翻转则为 pairCount，否则 1)。
                                // 例：数量1 + 勾选"1对X翻转" + X=2 → 1×2 = 2片（左右各1片），不是1片也不是3片。
                                val perPiece = if (info.pairFlip) info.pairCount.coerceAtLeast(1) else 1
                                val q = info.qty.coerceAtLeast(1) * perPiece
                                totalPieces += q
                                val fab = info.fabric.trim().ifEmpty { "未标" }
                                byFabric[fab] = (byFabric[fab] ?: 0) + q
                            }
                            if (totalPieces == 0) "" else buildString {
                                append("共 $totalPieces 片")
                                if (byFabric.isNotEmpty()) {
                                    append(" · ")
                                    append(byFabric.entries.joinToString(" ") { "${it.key}${it.value}" })
                                }
                            }
                        }
                    }

                    // 裁片信息标签（图3样式）：裁片名[尺码] / 面料 / 面积cm²|缝mm
                    val pieceInfoLabels: Map<Int, List<String>> = remember(
                        model, pieceInfoMap, currentUnit, pieceEdgeSeamsMm, showPieceInfo, gradedVisibleIds
                    ) {
                        val m = model ?: return@remember emptyMap()
                        if (!showPieceInfo || pieceInfoMap.isEmpty()) return@remember emptyMap()
                        val labels = mutableMapOf<Int, List<String>>()
                        for (ent in m.entities) {
                            if (ent !is DxfEntity.PolylineEntity || ent.points.size < 3) continue
                            if (gradedVisibleIds != null && ent.id !in gradedVisibleIds) continue
                            if (ent.id !in pieceOuterIds) continue
                            val info = pieceInfoMap[ent.id] ?: continue
                            // 需求3：裁片面积不再常驻显示，只有点「面积」测量工具时才标注（见 measuredAreas）。
                            // 这里只保留 名称 / 面料 / 缝份 三行信息。
                            val seams = pieceEdgeSeamsMm[ent.id]
                            val validSeams = seams?.map { abs(it) }?.filter { it > 0.01f }.orEmpty()
                            val avgSeam = if (validSeams.isNotEmpty()) validSeams.average().toFloat() else null
                            val nameLine = buildString {
                                append(info.name.ifEmpty { "裁片" })
                                if (info.size.isNotEmpty()) append(" [${info.size}]")
                            }
                            val fabricLine = "面料: ${info.fabric.ifEmpty { "—" }}"
                            val lines = mutableListOf(nameLine, fabricLine)
                            if (avgSeam != null) lines.add(String.format(Locale.US, "缝%dmm", avgSeam.roundToInt()))
                            labels[ent.id] = lines
                        }
                        labels
                    }

                    // 布纹线：优先识别 DXF 自带的布纹线（裁片内部最长的直线段，两端落在裁片内、
                    // 长度≥裁片对角线40%）。识别不到时不再自动生成（裁片中间的虚线本身就是布纹线）。
                    // 双击裁片设置“手动角度”布纹的，仍按设置在裁片中心生成。
                    val pieceGrainLines: Map<Int, Pair<Pt2D, Pt2D>> = remember(
                        model, pieceInfoMap, gradedVisibleIds, symMirrorOuterIds
                    ) {
                        val m = model ?: return@remember emptyMap()
                        // PDF 矢量导入无裁片/布纹语义：直接跳过，避免数千条线逐 outer 全表扫描的 O(n²) 卡死主线程。
                        if (m.entities.firstOrNull()?.layer == "PDF_IMPORT") return@remember emptyMap()
                        val lines = mutableMapOf<Int, Pair<Pt2D, Pt2D>>()
                        // 复用预计算的 pieceOuterIds，避免 PDF 数千条线逐条 isPieceOuter 的 O(n²) 卡顿。
                        val outers = m.entities.filterIsInstance<DxfEntity.PolylineEntity>()
                            .filter { it.points.size >= 3 && it.id in pieceOuterIds }
                        if (outers.isEmpty()) return@remember emptyMap()
                        fun isGrainLayer(layer: String): Boolean {
                            val up = layer.uppercase(Locale.ROOT)
                            // 原纸版布纹线：本套纸样在图层 5/7（每片一条固定短垂直线）。
                            // 注意：图层 8 是对称/标注线（含前后片对称中线），不能再当布纹层，否则会把对称中线误认成布纹。
                            return up == "5" || up == "7" || up.startsWith("5-") || up.startsWith("7-") ||
                                up.contains("GRAIN") || layer.contains("布纹") ||
                                up.contains("WEFT") || up.contains("WARP")
                        }
                        for (outer in outers) {
                            if (gradedVisibleIds != null && outer.id !in gradedVisibleIds) continue
                            // 对称镜像出的外轮廓不重复画布纹线：一个对称裁片只保留原片的一条布纹线。
                            if (outer.id in symMirrorOuterIds) continue
                            val info = pieceInfoMap[outer.id]
                            val poly = cleanClosedPolygonVertices(outer.points)
                            if (poly.size < 3) continue
                            val bb = entityBounds(outer)
                            val cx = (bb[0] + bb[2]) * 0.5f
                            val cy = (bb[1] + bb[3]) * 0.5f
                            val diag = polyDiagonal(poly)
                            val grainMode = info?.grainMode ?: 0

                            // 布纹线长度上限：不超过裁片短边的一小段，避免长线贯穿整片
                            val grainHalf = min(bb[2] - bb[0], bb[3] - bb[1]) * 0.15f
                            // ---- 手动模式(3)：按设置角度在质心生成 ----
                            if (grainMode == 3) {
                                val rad = info!!.grainAngleDeg * (PI / 180.0).toFloat()
                                val dx = cos(rad) * grainHalf
                                val dy = sin(rad) * grainHalf
                                lines[outer.id] = Pt2D(cx - dx, cy - dy) to Pt2D(cx + dx, cy + dy)
                                continue
                            }
                            // ---- 水平(1) / 垂直(2)：按质心生成对应方向 ----
                            if (grainMode == 1 || grainMode == 2) {
                                lines[outer.id] = if (grainMode == 1) {
                                    Pt2D(cx - grainHalf, cy) to Pt2D(cx + grainHalf, cy)
                                } else {
                                    Pt2D(cx, cy - grainHalf) to Pt2D(cx, cy + grainHalf)
                                }
                                continue
                            }
                            // ---- 原纸版模式(0)：优先识别原纸版自带布纹线（层5/7 的固定短垂直线） ----
                            // 布纹线只占裁片一小段，阈值放宽到 0.15；关键是要排除对称中线（贯穿高度≥60%）与横跨长线。
                            val minLen = diag * 0.15f
                            val edgeTol = diag * 0.06f
                            val inside = { p: Pt2D ->
                                isPointInsidePolygon(p, poly) || isPointNearPolygonBoundary(p, poly, edgeTol)
                            }
                            // Triple = (线段, 长度, 是否原纸版布纹图层)
                            val candidates = mutableListOf<Triple<Pair<Pt2D, Pt2D>, Float, Boolean>>()
                            for (le in m.entities) {
                                if (le.id == outer.id) continue
                                if (le is DxfEntity.TextEntity) continue
                                val src = when (le) {
                                    is DxfEntity.LineEntity -> isGrainLayer(le.layer)
                                    is DxfEntity.PolylineEntity -> isGrainLayer(le.layer)
                                    else -> false
                                }
                                val seg: Pair<Pt2D, Pt2D>? = when (le) {
                                    is DxfEntity.LineEntity -> le.start to le.end
                                    is DxfEntity.PolylineEntity -> {
                                        if (le.closed || le.points.size < 2) null
                                        else {
                                            val pts = le.points
                                            var pathLen = 0f
                                            for (i in 0 until pts.size - 1) {
                                                pathLen += hypot(pts[i + 1].x - pts[i].x, pts[i + 1].y - pts[i].y)
                                            }
                                            val endDist = hypot(pts.last().x - pts.first().x, pts.last().y - pts.first().y)
                                            if (pathLen > 0f && endDist / pathLen >= 0.95f) pts.first() to pts.last() else null
                                        }
                                    }
                                    else -> null
                                }
                                val s = seg ?: continue
                                val len = hypot(s.first.x - s.second.x, s.first.y - s.second.y)
                                // 原纸版布纹图层(5/7)的线不受 minLen 限制（领子布纹线仅 9mm，远小于通用阈值）；
                                // 非布纹层的兜底直线才要求足够长，避免噪声线段被误认。
                                if (!src && len < minLen) continue
                                val mid = Pt2D((s.first.x + s.second.x) * 0.5f, (s.first.y + s.second.y) * 0.5f)
                                if (!inside(mid) || !inside(s.first) || !inside(s.second)) continue
                                // 排除对称线（M线）：层8垂直中线 / 层6横跨长线，不能当布纹
                                if (isMirrorLikeSegment(s, cx, bb[2] - bb[0], bb[3] - bb[1])) continue
                                candidates.add(Triple(s, len, src))
                            }
                            // 优先原纸版布纹图层(5/7)的线（层5/7为重合副本，取最长即可）；其次取内部最长直线段
                            val best = candidates.filter { it.third }.maxByOrNull { it.second }
                                ?: candidates.maxByOrNull { it.second }
                            if (best != null) {
                                // 以原布纹线中点与方向为准，截断到长度上限（避免布纹线过长贯穿裁片）
                                val seg = best.first
                                val mx = (seg.first.x + seg.second.x) * 0.5f
                                val my = (seg.first.y + seg.second.y) * 0.5f
                                val dx = seg.second.x - seg.first.x
                                val dy = seg.second.y - seg.first.y
                                val curLen = hypot(dx, dy)
                                val maxLen = min(bb[2] - bb[0], bb[3] - bb[1]) * 0.40f
                                val clipped = if (curLen > maxLen && curLen > 1e-6f) {
                                    val k = (maxLen * 0.5f) / curLen
                                    Pt2D(mx - dx * k, my - dy * k) to Pt2D(mx + dx * k, my + dy * k)
                                } else seg
                                lines[outer.id] = clipped
                            }
                        }
                        lines
                    }

                    // 需求1：稳定的裁片填色映射。旧版按遍历顺序 pieceColorIndex 递增取色，
                    // 全码下 entVisible 过滤 + 实体顺序变化会让颜色索引错乱/失效；改为按裁片外轮廓
                    // （可见集合内）确定性地分配颜色：按裁片=每片一个色，按面料=同面料同色。
                    val pieceFillColorMap: Map<Int, Color> = remember(
                        model, pieceInfoMap, gradedVisibleIds, pieceFillMode, pieceInfoLabels
                    ) {
                        val m = model ?: return@remember emptyMap()
                        // PDF 矢量导入无裁片填色语义：直接跳过，避免数千条线的无谓计算。
                        if (m.entities.firstOrNull()?.layer == "PDF_IMPORT") return@remember emptyMap()
                        // 复用预计算的 pieceOuterIds（O(1) 查表），避免对 PDF 数千条线逐条
                        // 调 isPieceOuter 造成 O(n²) 卡死主线程（PDF 打不开的根因之一）。
                        val outers = m.entities.filterIsInstance<DxfEntity.PolylineEntity>()
                            .filter { it.points.size >= 3 && it.id in pieceOuterIds }
                            .filter { gradedVisibleIds == null || it.id in gradedVisibleIds }
                            .sortedBy { it.id }
                        val result = mutableMapOf<Int, Color>()
                        if (pieceFillMode == 1) {
                            // 按面料：同面料同色（面料名确定性地映射到调色板）
                            val fabricIndex = mutableMapOf<String, Int>()
                            var next = 0
                            for (ent in outers) {
                                val fabric = pieceInfoMap[ent.id]?.fabric?.trim().orEmpty()
                                val key = fabric.ifEmpty { "—" }
                                val idx = fabricIndex.getOrPut(key) { next++ }
                                result[ent.id] = PIECE_FILL_PALETTE_BASE[idx % PIECE_FILL_PALETTE_BASE.size]
                            }
                        } else {
                            // 按裁片：每个可见外轮廓一个不同色，按 id 排序保证稳定
                            outers.forEachIndexed { i, ent ->
                                result[ent.id] = PIECE_FILL_PALETTE_BASE[i % PIECE_FILL_PALETTE_BASE.size]
                            }
                        }
                        result
                    }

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
                    var pointToPointPts by remember { mutableStateOf<List<Pt2D>>(emptyList()) }

                    var shadowToggleEnabled by remember { mutableStateOf(true) }

                    fun commitModelChange(nextModel: DxfModel, pushUndo: Boolean = true) {
                        val current = model ?: return
                        if (pushUndo) {
                            undoStack = undoStack + current
                            redoStack = emptyList()
                        }
                        model = nextModel
                        // 缝份跟随实线：被记录过边宽的裁片轮廓一旦改动就标脏，
                        // 由缝份同步逻辑静默重算，不需要再点一次「缝份」
                        if (pieceEdgeSeamsMm.isNotEmpty()) {
                            val tracked = pieceEdgeSeamsMm.keys
                            fun outlineMap(m: DxfModel): Map<Int, List<Pt2D>> =
                                m.entities.filterIsInstance<DxfEntity.PolylineEntity>()
                                    .filter { it.id in tracked }
                                    .associate { it.id to it.points }
                            val oldOut = outlineMap(current)
                            val newOut = outlineMap(nextModel)
                            if (oldOut != newOut) {
                                val next = seamDirtyPieceIds.toMutableSet()
                                for ((pid, pts) in oldOut) {
                                    if (newOut[pid] != pts) next.add(pid)
                                }
                                for (pid in newOut.keys) {
                                    if (pid !in oldOut) next.add(pid)
                                }
                                seamDirtyPieceIds = next
                            }
                        }
                    }

                    fun ensureShadowSnapshotForGroup(current: DxfModel, targetGroupIds: Set<Int>): DxfModel {
                        var changed = false
                        val updated = current.entities.map { ent ->
                            if (ent.id in targetGroupIds && ent is DxfEntity.PolylineEntity) {
                                val initEnt = allInitialEntities[ent.id] as? DxfEntity.PolylineEntity
                                val baseShadowPts = initEnt?.points?.takeIf { it.isNotEmpty() }
                                    ?: if (ent.shadowPoints.isEmpty()) ent.points.toList() else ent.shadowPoints
                                val baseShadowCtrl = initEnt?.controlPoints?.takeIf { it.isNotEmpty() }
                                    ?: if (ent.shadowControlPoints.isEmpty()) ent.controlPoints.toList() else ent.shadowControlPoints
                                if (ent.showShadow != shadowToggleEnabled || ent.shadowPoints.isEmpty()) {
                                    changed = true
                                    ent.copy(
                                        shadowPoints = baseShadowPts,
                                        shadowControlPoints = baseShadowCtrl,
                                        showShadow = shadowToggleEnabled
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

                    fun toggleGlobalShadowDisplay() {
                        val current = model ?: return
                        val nextState = !shadowToggleEnabled
                        shadowToggleEnabled = nextState
                        val updated = current.entities.map { ent ->
                            if (ent is DxfEntity.PolylineEntity) {
                                val initEnt = allInitialEntities[ent.id] as? DxfEntity.PolylineEntity
                                val baseShadowPts = initEnt?.points?.takeIf { it.isNotEmpty() }
                                    ?: if (ent.shadowPoints.isEmpty()) ent.points.toList() else ent.shadowPoints
                                val baseShadowCtrl = initEnt?.controlPoints?.takeIf { it.isNotEmpty() }
                                    ?: if (ent.shadowControlPoints.isEmpty()) ent.controlPoints.toList() else ent.shadowControlPoints
                                val hasMoved = baseShadowPts.size == ent.points.size &&
                                    baseShadowPts.indices.any { idx ->
                                        hypot(baseShadowPts[idx].x - ent.points[idx].x, baseShadowPts[idx].y - ent.points[idx].y) > 0.1f
                                    }
                                ent.copy(
                                    shadowPoints = baseShadowPts,
                                    shadowControlPoints = baseShadowCtrl,
                                    showShadow = nextState && (hasMoved || ent.showShadow)
                                )
                            } else {
                                ent
                            }
                        }
                        model = current.copy(entities = updated)
                        statusText = if (nextState) "影子显示已打开" else "影子显示已关闭"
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
                            statusText = "选裁片：第一次点选择，第二次点取消选择，可多选"
                        } else {
                            val combined = LinkedHashSet<Int>()
                            validOuterIds.forEach { oid ->
                                val anchor = current.entities.firstOrNull { it.id == oid }
                                if (anchor != null) {
                                    combined.addAll(collectPieceGroupIds(current.entities, anchor))
                                }
                            }
                            // 整体联动：全码下把同一裁片的所有尺码实体纳入选中组，移动时整片一起动。
                            // 左右对称片是独立裁片，不并进来（移动左右片互不干涉）。
                            val expanded = expandPieceIdsToLinkedGroup(current, combined)
                            combined.addAll(expanded)
                            selectedId = validOuterIds.first()
                            lockedPieceGroupIds = combined
                            transformPivot = computeGroupAnchor(current.entities, combined)
                            val linkNote = if (current.gradedIdMeta.isNotEmpty()) "（含各尺码）" else ""
                            statusText = "已选 ${validOuterIds.size} 个裁片（${combined.size} 项）$linkNote，单指拖移或双击输数值"
                        }
                    }

                    fun restorePiecesToInitialHome() {
                        val current = model ?: return
                        val outerIds = current.entities.filterIsInstance<DxfEntity.PolylineEntity>()
                            .filter { it.points.size >= 3 && isPieceOuter(it, current.entities) }
                            .map { it.id }
                            .toSet()
                        if (outerIds.isEmpty()) {
                            statusText = "当前没有裁片可归位"
                            return
                        }
                        val targets = if (selectedOuterPieceIds.isNotEmpty()) selectedOuterPieceIds else outerIds
                        val groupIds = LinkedHashSet<Int>()
                        // 需求2：虚线(缝份/内部线)与实线是一个整体。优先复用「选中/移动时」的联动组
                        // lockedPieceGroupIds——它就是拖动时实线连同虚线一起移动的集合，归位必须用同一个组，
                        // 否则全码拼接后几何重算会把缝份虚线漏掉，出现「实线归位、虚线留在原地」。
                        if (selectedOuterPieceIds.isNotEmpty() && lockedPieceGroupIds.isNotEmpty()) {
                            groupIds.addAll(lockedPieceGroupIds)
                        }
                        targets.forEach { oid ->
                            val anchor = current.entities.firstOrNull { it.id == oid }
                            if (anchor != null) {
                                val collected = collectPieceGroupIds(current.entities, anchor)
                                groupIds.addAll(collected)
                                // 兜底：按 ownerPieceId 精确归属，确保缝份虚线不因几何误判而漏收
                                current.entities.forEach { e ->
                                    if (e.ownerPieceId == oid || e.ownerPieceId == anchor.ownerPieceId) groupIds.add(e.id)
                                }
                            }
                        }
                        // 全码：把同一裁片的所有尺码一起归位（与移动联动一致）
                        groupIds.addAll(expandPieceIdsToLinkedGroup(current, groupIds))
                        if (groupIds.isEmpty()) {
                            statusText = "未找到这些裁片的初始记录"
                            return
                        }
                        var restored = 0
                        val updatedEntities = current.entities.map { ent ->
                            if (ent.id in groupIds) {
                                val initEnt = allInitialEntities[ent.id]
                                if (initEnt != null) { restored++; initEnt } else ent
                            } else ent
                        }
                        if (restored == 0) {
                            statusText = "裁片已处于初始位置"
                            return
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
                        rebuildPieceSelectionFromOuterIds(nextModel, targets)
                        fitCounter++
                        statusText = String.format(Locale.US, "已归位 %d 个裁片并居中显示", targets.size)
                    }

                    fun selectPieceAtTap(tapWorld: Pt2D) {
                        val current = model ?: return
                        // 网状图关闭时忽略不可见尺码的裁片，避免点选到隐藏层
                        val visibleEnts = if (gradedVisibleIds != null) {
                            current.entities.filter { it.id in gradedVisibleIds }
                        } else {
                            current.entities
                        }
                        val hitPiece = findContainingPieceAtPoint(tapWorld, visibleEnts, 3.0f)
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
                        // 旋转模式下点选裁片即自动激活，无需先切到“选裁片”
                        if (selectedId < 0 && lockedPieceGroupIds.isEmpty()) {
                            val visibleEnts = if (gradedVisibleIds != null) {
                                current.entities.filter { it.id in gradedVisibleIds }
                            } else {
                                current.entities
                            }
                            val hit = findContainingPieceAtPoint(tapWorld, visibleEnts, 3.0f)
                            if (hit != null) selectPieceAtTap(tapWorld)
                        }
                        val (snapped, hitSnap) = if (snapEnabled) {
                            snapOntoEndpointsOnly(tapWorld, current.entities, snapRadiusWorld)
                        } else {
                            tapWorld to false
                        }
                        transformPivot = if (hitSnap) snapped else tapWorld
                        statusText = if (hitSnap) "旋转中心已吸附端点，单指拖动旋转或双击选角度" else "已设旋转中心，单指拖动旋转或双击选角度"
                    }

                    fun rebuildUnifiedConnectedSeamForPiece(
                        piece: DxfEntity.PolylineEntity,
                        perSegMm: List<Float>,
                        statusMsg: String,
                        silent: Boolean = false
                    ) {
                        val current = model ?: return
                        // 【只针对实线放缝】缝份只能从“实线裁片轮廓”生成一次。
                        // 若误把已有的虚线缝份线/内部线当作基准，就会在缝份基础上再放一层，
                        // 出现“实线外2cm + 虚线外2cm = 4cm”的双重缝份。这里硬性拦住。
                        if (!isOuterSolidEntity(piece)) {
                            if (!silent) statusText = "缝份只能加在实线裁片轮廓上，不能加在虚线/缝份线上"
                            return
                        }
                        val cleanPoly = seamCanonicalPoly(piece.points)
                        if (cleanPoly.size < 3) return
                        val n = cleanPoly.size
                        // 保留符号：正=向外加缝，负=向内缩缝
                        val widthsMm = List(n) { idx -> perSegMm.getOrElse(idx) { 0f } }
                        // 缝份线 = 实线等距外扩设定宽度（设多少画多少，不再翻倍/反折）；
                        // 角部走 miter/bevel 对称对接，缝份线与实线各边平行且等长、闭合无断口。
                        val seamOutMm = seamCutWidthsMm(widthsMm)
                        val foldGuideMm = seamFoldBackWidthsMm(widthsMm)
                        val hasFoldBack = foldGuideMm.any { it > 0.05f }
                        val offsetsUnit = List(n) { idx -> seamOutMm[idx] / currentUnit.mmFactor }
                        val guideUnit = List(n) { idx -> foldGuideMm[idx] / currentUnit.mmFactor }
                        val foldThresholdUnit = SEAM_FOLDBACK_MM / currentUnit.mmFactor
                        val maxInward = inwardOffsetLimitUnit(cleanPoly)
                        val unifiedSeamPts = offsetClosedPolygonSigned(
                            poly = cleanPoly,
                            signedOffsetsUnit = offsetsUnit,
                            foldBackThresholdUnit = foldThresholdUnit,
                            maxInwardUnit = maxInward
                        )
                        val foldGuidePts = if (hasFoldBack) offsetClosedPolygonSigned(
                            poly = cleanPoly,
                            signedOffsetsUnit = guideUnit,
                            foldBackThresholdUnit = foldThresholdUnit,
                            maxInwardUnit = maxInward
                        ) else emptyList()

                        val primarySeam = (current.entities.firstOrNull {
                            it is DxfEntity.PolylineEntity && it.ownerPieceId == piece.id &&
                                it.layer.startsWith("PIECE_SEAM_DASH")
                        } ?: current.entities.firstOrNull {
                            it is DxfEntity.PolylineEntity && it.ownerPieceId == piece.id &&
                                isSeamEntity(it) && !it.layer.startsWith("PIECE_SEAM_FOLD")
                        }) as? DxfEntity.PolylineEntity

                        val primaryId = primarySeam?.id
                        // 清掉本裁片的所有历史缝份线，只保留本次由实线等距放出的一条。
                        // 关键：DXF 导入自带的缝份虚线 layer 未必含 SEAM，归属也可能为空，
                        // 只靠 isSeamEntity 判不住，会残留成“实线放2cm + 旧虚线再放2cm = 4cm”的双层缝份。
                        // 因此这里对“围绕本轮廓、面积/质心接近、闭合的虚线圈”同样按旧缝份清除。
                        val outlineArea = polygonAreaAbs(cleanPoly)
                        val outlineCenter = polygonCentroid(cleanPoly)
                        val outlineDiag = max(polyDiagonal(cleanPoly), 1f)
                        fun isOldSeamRing(ent: DxfEntity): Boolean {
                            if (ent !is DxfEntity.PolylineEntity) return false
                            if (!ent.closed || ent.points.size < 3) return false
                            if (ent.lineStyle != PolylineLineStyle.DASHED && !ent.isInternal) return false
                            val p = cleanClosedPolygonVertices(ent.points)
                            if (p.size < 3) return false
                            val a = polygonAreaAbs(p)
                            if (a < outlineArea * 0.25f || a > outlineArea * 6f) return false
                            val c = polygonCentroid(p)
                            return hypot(c.x - outlineCenter.x, c.y - outlineCenter.y) <= outlineDiag * 0.6f
                        }
                        val kept = current.entities.filterNot { ent ->
                            if (ent.id == piece.id || ent.id == primaryId) return@filterNot false
                            // 明确归属别的裁片的线一律不动，避免误删其他裁片缝份
                            val owner = ent.ownerPieceId
                            if (owner != null && owner != piece.id) return@filterNot false
                            val markedSeam = isSeamEntity(ent) ||
                                (ent is DxfEntity.PolylineEntity && (
                                    ent.layer.startsWith("PIECE_SEAM") ||
                                    ent.layer.startsWith("NEW_PIECE_SEAM")))
                            // 无归属或归属本裁片、且几何上围绕本轮廓的旧虚线圈 → 旧缝份，清掉
                            markedSeam || isOldSeamRing(ent)
                        }

                        if (unifiedSeamPts.size < 3) {
                            val keptZero = kept.filterNot { it.id == primaryId }
                            val bZero = computeBounds(keptZero)
                            val zeroModel = current.copy(
                                entities = keptZero,
                                minX = bZero[0],
                                minY = bZero[1],
                                maxX = bZero[2],
                                maxY = bZero[3]
                            )
                            pieceEdgeSeamsMm = pieceEdgeSeamsMm - piece.id
                            commitModelChange(zeroModel, pushUndo = !silent)
                            if (!silent) {
                                rebuildPieceSelectionFromOuterIds(zeroModel, selectedOuterPieceIds + piece.id)
                                statusText = "该裁片缝份宽度为 0，已移除缝份线"
                            }
                            return
                        }

                        val defaultZipEntry = zipSession?.entries?.firstOrNull { it.parsedAsText }?.name
                        val seamBase = if (primarySeam != null) {
                            kept.map { ent ->
                                if (ent.id == primarySeam.id) {
                                    primarySeam.copy(
                                        layer = "PIECE_SEAM_DASH",
                                        points = unifiedSeamPts,
                                        closed = true,
                                        isInternal = true,
                                        lineStyle = PolylineLineStyle.DASHED,
                                        controlPoints = unifiedSeamPts,
                                        arcControlFlags = List(unifiedSeamPts.size) { false }
                                    )
                                } else {
                                    ent
                                }
                            }
                        } else {
                            val seamEnt = DxfEntity.PolylineEntity(
                                id = nextEntityId++,
                                layer = "PIECE_SEAM_DASH",
                                points = unifiedSeamPts,
                                closed = true,
                                isInternal = true,
                                colorArgb = piece.colorArgb ?: DrawColorPreset.CYAN.color.toArgb(),
                                dxfColorIndex = piece.dxfColorIndex ?: DrawColorPreset.CYAN.dxfColorIndex,
                                controlPoints = unifiedSeamPts,
                                arcControlFlags = List(unifiedSeamPts.size) { false },
                                sourceZipEntry = defaultZipEntry,
                                lineStyle = PolylineLineStyle.DASHED,
                                strokeWidthPx = activeLineThickness.pxWidth,
                                ownerPieceId = piece.id
                            )
                            kept + seamEnt
                        }
                        // 折转线：seamFoldBackWidthsMm 恒为 0，hasFoldBack=false，故此分支不再生成折转线。
                        // 保留代码仅为兼容既有调用结构，缝份只有一条等距闭合线。
                        val updatedEntities = if (foldGuidePts.size >= 3) {
                            seamBase + DxfEntity.PolylineEntity(
                                id = nextEntityId++,
                                layer = "PIECE_SEAM_FOLD",
                                points = foldGuidePts,
                                closed = true,
                                isInternal = true,
                                colorArgb = piece.colorArgb ?: DrawColorPreset.CYAN.color.toArgb(),
                                dxfColorIndex = piece.dxfColorIndex ?: DrawColorPreset.CYAN.dxfColorIndex,
                                controlPoints = foldGuidePts,
                                arcControlFlags = List(foldGuidePts.size) { false },
                                sourceZipEntry = defaultZipEntry,
                                lineStyle = PolylineLineStyle.DASHED,
                                strokeWidthPx = activeLineThickness.pxWidth,
                                ownerPieceId = piece.id
                            )
                        } else {
                            seamBase
                        }

                        pieceEdgeSeamsMm = pieceEdgeSeamsMm + (piece.id to widthsMm)
                        val b = computeBounds(updatedEntities)
                        val nextModel = current.copy(
                            entities = updatedEntities,
                            minX = b[0],
                            minY = b[1],
                            maxX = b[2],
                            maxY = b[3]
                        )
                        commitModelChange(nextModel, pushUndo = !silent)
                        if (!silent) {
                            rebuildPieceSelectionFromOuterIds(nextModel, selectedOuterPieceIds + piece.id)
                            statusText = statusMsg
                        }
                    }

                    fun applySeamAllowanceToPiece(piece: DxfEntity.PolylineEntity, seamWidthMmVal: Float) {
                        val cleanPoly = seamCanonicalPoly(piece.points)
                        if (cleanPoly.size < 3) return
                        val uniformList = List(cleanPoly.size) { seamWidthMmVal }
                        // 提示用真正生效的数值：只有内缩超过裁片内切半径才会被夹，
                        // 正常输入显示的就是输入值，不再出现"提示与实际不一致"
                        val limitMm = inwardOffsetLimitUnit(cleanPoly) * currentUnit.mmFactor
                        val effMm = if (seamWidthMmVal < 0f) max(seamWidthMmVal, -limitMm) else seamWidthMmVal
                        val clipped = seamWidthMmVal < 0f && effMm > seamWidthMmVal + 1e-4f
                        val dVal = effMm / currentUnit.mmFactor
                        val msg = if (abs(seamWidthMmVal) <= 1e-4f) {
                            "缝份宽度 0，已移除该裁片缝份线"
                        } else if (seamWidthMmVal < 0f && clipped) {
                            String.format(
                                Locale.US,
                                "输入 %.2f %s 超出该裁片可内缩量，实际向内缩 %.2f %s",
                                abs(seamWidthMmVal / currentUnit.mmFactor),
                                currentUnit.label,
                                abs(dVal),
                                currentUnit.label
                            )
                        } else if (seamWidthMmVal < 0f) {
                            String.format(
                                Locale.US,
                                "已四周向内缩 %.2f %s（轮廓内移）",
                                abs(dVal),
                                currentUnit.label
                            )
                        } else {
                            String.format(
                                Locale.US,
                                "已加四周连续缝份 %.2f %s（实线等距外扩，闭合无断口，角部对称对接）",
                                dVal,
                                currentUnit.label
                            )
                        }
                        rebuildUnifiedConnectedSeamForPiece(piece, uniformList, msg)
                    }

                    fun applySingleEdgeSeamToPiece(
                        piece: DxfEntity.PolylineEntity,
                        hitSegIndex: Int,
                        seamWidthMmVal: Float
                    ) {
                        val current = model ?: return
                        val cleanPoly = seamCanonicalPoly(piece.points)
                        if (cleanPoly.size < 3) return
                        val n = cleanPoly.size

                        val recorded = pieceEdgeSeamsMm[piece.id]
                        val existingList: List<Float> = when {
                            recorded != null && recorded.size == n -> recorded
                            recorded != null && recorded.isNotEmpty() -> resamplePerEdgeWidths(recorded, n)
                            else -> {
                                val existingSeam = current.entities.firstOrNull {
                                    it is DxfEntity.PolylineEntity &&
                                        it.ownerPieceId == piece.id &&
                                        isSeamEntity(it)
                                } as? DxfEntity.PolylineEntity
                                if (existingSeam != null && existingSeam.points.size >= 3) {
                                    val inferred = inferPerEdgeWidthsMm(
                                        poly = cleanPoly,
                                        seamPoly = cleanClosedPolygonVertices(existingSeam.points),
                                        mmPerUnit = currentUnit.mmFactor
                                    )
                                    // 反推值若彼此接近（说明原本是等宽缝），统一成中位数，
                                    // 避免反推误差把其它边的宽度也改掉，看起来像"四周一起加了"
                                    val nz = inferred.filter { it > 0.05f }
                                    if (nz.size >= 3) {
                                        val sortedNz = nz.sorted()
                                        val med = sortedNz[sortedNz.size / 2]
                                        val spread = (sortedNz.last() - sortedNz.first()) / max(med, 0.1f)
                                        if (spread < 0.35f) List(n) { med } else inferred
                                    } else {
                                        inferred
                                    }
                                } else {
                                    List(n) { 0f }
                                }
                            }
                        }

                        val targetSegIndex = hitSegIndex.coerceIn(0, n - 1)

                        // DXF 的一条直边常被采样成多段共线小段。给“一条边”加缝时，
                        // 要把与命中段共线、且首尾相接的整组小段一起设为同一宽度，
                        // 否则只有一段被抬高、相邻段仍为 0，就会出现一段段的锯齿。
                        val targetTangent = segmentTangent(cleanPoly, targetSegIndex)
                        val collinearSet = HashSet<Int>()
                        collinearSet.add(targetSegIndex)
                        // 沿轮廓向前、向后各扩展一次，收集方向一致且端点相接的段
                        for (dir in listOf(1, -1)) {
                            var cur = targetSegIndex
                            while (true) {
                                val nextIdx = ((cur + dir) % n + n) % n
                                if (nextIdx == targetSegIndex || nextIdx in collinearSet) break
                                val t2 = segmentTangent(cleanPoly, nextIdx)
                                val dot = targetTangent.x * t2.x + targetTangent.y * t2.y
                                if (dot < 0.985f) break // 方向明显不同（转角），停止
                                // 端点必须相接（命中段终点 == 相邻段起点，或反之）
                                val joined = if (dir > 0) {
                                    val aEnd = cleanPoly[(cur + 1) % n]
                                    val bStart = cleanPoly[nextIdx]
                                    hypot(aEnd.x - bStart.x, aEnd.y - bStart.y) <= 1e-3f
                                } else {
                                    val aStart = cleanPoly[cur]
                                    val bEnd = cleanPoly[(nextIdx + 1) % n]
                                    hypot(aStart.x - bEnd.x, aStart.y - bEnd.y) <= 1e-3f
                                }
                                if (!joined) break
                                collinearSet.add(nextIdx)
                                cur = nextIdx
                            }
                        }
                        // 其余边严格沿用原值（含负值），只替换命中的整条共线边
                        val nextPerSegMm = existingList.mapIndexed { idx, oldMm ->
                            if (idx in collinearSet) seamWidthMmVal else oldMm
                        }
                        pieceEdgeSeamsMm = pieceEdgeSeamsMm + (piece.id to nextPerSegMm)

                        val dVal = seamWidthMmVal / currentUnit.mmFactor
                        val msg = if (seamWidthMmVal < 0f) {
                            String.format(
                                Locale.US,
                                "第 %d 边向内缩 %.2f %s，其余边保持不变",
                                targetSegIndex + 1,
                                abs(dVal),
                                currentUnit.label
                            )
                        } else {
                            String.format(
                                Locale.US,
                                "第 %d 边缝份 %.2f %s，其余边保持原宽并与四周对接",
                                targetSegIndex + 1,
                                dVal,
                                currentUnit.label
                            )
                        }
                        rebuildUnifiedConnectedSeamForPiece(piece, nextPerSegMm, msg)
                    }

                    fun handleSeamAllowanceTap(tapWorld: Pt2D, hitToleranceWorld: Float) {
                        val current = model ?: return
                        val solidPolys = current.entities.filterIsInstance<DxfEntity.PolylineEntity>()
                            .filter { it.points.size >= 3 && isOuterSolidEntity(it) }
                        if (solidPolys.isEmpty()) {
                            statusText = "当前没有裁片轮廓，先新建或打开裁片再加缝份"
                            return
                        }

                        var hitPiece: DxfEntity.PolylineEntity? = null
                        var hitEdgeIdx = -1
                        var bestDist = Float.MAX_VALUE

                        // 贴边判定只看「到该边的绝对距离」，且容差按所属裁片自身对角线取值。
                        // 缝份线不参与（isOuterSolidEntity 已排除），避免点到上一轮缝份线被判成裁片。
                        // 取绝对距离最小者，而不是比例最小者，确保命中的就是手指压住的那条边。
                        for (poly in solidPolys) {
                            val cleanPoly = seamCanonicalPoly(poly.points)
                            val m = cleanPoly.size
                            if (m < 3) continue
                            val ownDiag = max(polyDiagonal(cleanPoly), 1e-4f)
                            val tol = (hitToleranceWorld * 1.8f)
                                .coerceAtMost(ownDiag * 0.06f)
                                .coerceAtLeast(ownDiag * 0.004f)
                            for (i in 0 until m) {
                                val d = distToSegment(tapWorld, cleanPoly[i], cleanPoly[(i + 1) % m])
                                if (d <= tol && d < bestDist) {
                                    bestDist = d
                                    hitPiece = poly
                                    hitEdgeIdx = i
                                }
                            }
                        }

                        if (hitPiece != null && hitEdgeIdx >= 0) {
                            // 记住这条边：随后双击改宽度也能只作用于它
                            seamPickPieceId = hitPiece.id
                            seamPickEdgeIdx = hitEdgeIdx
                            applySingleEdgeSeamToPiece(hitPiece, hitEdgeIdx, seamAllowanceMm)
                            return
                        }

                        val centerPiece = findContainingPieceAtPoint(tapWorld, current.entities, hitToleranceWorld)
                        if (centerPiece != null) {
                            seamPickPieceId = -1
                            seamPickEdgeIdx = -1
                            applySeamAllowanceToPiece(centerPiece, seamAllowanceMm)
                        } else {
                            seamPickPieceId = -1
                            seamPickEdgeIdx = -1
                            statusText = "点裁片边加单边缝份，点裁片内部加四周缝份，双击改缝宽（负数向内缩）"
                        }
                    }

                    fun nextIndicesById(list: List<DxfEntity>, id: Int): Int =
                        list.indexOfFirst { it.id == id }

                    fun nextIndicesOf(src: List<DxfEntity>, working: List<DxfEntity>, pieceId: Int): Int {
                        // 1) 本工具生成的缝份线
                        val target = src.indexOfFirst {
                            it is DxfEntity.PolylineEntity && it.ownerPieceId == pieceId &&
                                it.layer.startsWith("PIECE_SEAM_DASH")
                        }
                        if (target >= 0) return working.indexOfFirst { it.id == src[target].id }
                        // 2) 图层明确标记为缝份的线
                        val alt = src.indexOfFirst {
                            it is DxfEntity.PolylineEntity && it.ownerPieceId == pieceId && isSeamEntity(it)
                        }
                        if (alt >= 0) return working.indexOfFirst { it.id == src[alt].id }
                        // 2.5) PDF 导入件：内框(净样)的 ownerPieceId 指向外框(毛样)锚点，
                        //      外框是虚线/内部线。缝份交换时据此找到外框，实现实虚对换、形状不变。
                        val pieceOwner = src.firstOrNull { it.id == pieceId }?.ownerPieceId
                        if (pieceOwner != null && pieceOwner != pieceId) {
                            val ownerIdx = src.indexOfFirst {
                                it.id == pieceOwner && it is DxfEntity.PolylineEntity && it.points.size >= 3 &&
                                    (it.lineStyle == PolylineLineStyle.DASHED || it.isInternal || isSeamEntity(it))
                            }
                            if (ownerIdx >= 0) return working.indexOfFirst { it.id == src[ownerIdx].id }
                        }

                        // 3) DXF 直接导入的裁片：内部虚线缝份往往没有 SEAM 图层标记，
                        //    但归属该裁片、闭合、虚线/内部线，且几何上是一圈贴近轮廓的相似多边形。
                        //    按“面积最接近外轮廓、质心最接近、点大多落在轮廓内”选出最像缝份的一圈。
                        val outline = src.firstOrNull { it.id == pieceId } as? DxfEntity.PolylineEntity
                            ?: return -1
                        val outlinePoly = cleanClosedPolygonVertices(outline.points)
                        if (outlinePoly.size < 3) return -1
                        val outlineArea = polygonAreaAbs(outlinePoly)
                        val outlineCenter = polygonCentroid(outlinePoly)
                        var bestIdx = -1
                        var bestScore = Float.POSITIVE_INFINITY
                        src.forEachIndexed { idx, ent ->
                            if (ent !is DxfEntity.PolylineEntity || ent.id == pieceId) return@forEachIndexed
                            if (ent.ownerPieceId != pieceId) return@forEachIndexed
                            if (!ent.closed || ent.points.size < 3) return@forEachIndexed
                            if (ent.layer.startsWith("PIECE_SEAM_FOLD")) return@forEachIndexed
                            val dashedLike = ent.lineStyle == PolylineLineStyle.DASHED || ent.isInternal || isSeamEntity(ent)
                            if (!dashedLike) return@forEachIndexed
                            val poly = cleanClosedPolygonVertices(ent.points)
                            if (poly.size < 3) return@forEachIndexed
                            val area = polygonAreaAbs(poly)
                            // 缝份圈面积应与轮廓同量级。毛样缝份外圈通常比净样大一圈，
                            // 旧上限 1.05f 过严会把真正的外框虚线缝份漏掉（与 assignPieceOwnershipOnLoad
                            // 的 1.80f 上限不一致），导致 DXF 导入后缝份交换"无反应"。放宽到 1.80f。
                            if (area < outlineArea * 0.30f || area > outlineArea * 1.80f) return@forEachIndexed
                            val center = polygonCentroid(poly)
                            val centerDist = hypot(center.x - outlineCenter.x, center.y - outlineCenter.y)
                            val areaDiff = abs(area - outlineArea)
                            val score = areaDiff + centerDist * max(polyDiagonal(outlinePoly), 1f) * 0.5f
                            if (score < bestScore) {
                                bestScore = score
                                bestIdx = idx
                            }
                        }
                        if (bestIdx >= 0) return working.indexOfFirst { it.id == src[bestIdx].id }
                        return -1
                    }

                    /**
                     * 缝份交换：互换裁片外轮廓(实线)与内部缝份(虚线)的“角色”，
                     * 但两条线的几何点保持不变——外观形状绝不被改变。
                     *   交换前：外圈=实线轮廓(净样)，内圈=虚线缝份(毛样/向内放)
                     *   交换后：内圈=实线轮廓(成为新的净样、可编辑、缝份基准)，
                     *           外圈=虚线缝份(成为新的缝份、向外放、随轮廓同步)
                     * 互换的是 lineStyle / isInternal / layer / ownerPieceId 等角色属性；
                     * pieceEdgeSeamsMm 的边宽取反以匹配新的“向外放”方向。
                     */
                    fun swapSeamWithOutlineForTargets() {
                        val current = model ?: return
                        val outerIds = current.entities.filterIsInstance<DxfEntity.PolylineEntity>()
                            .filter { it.points.size >= 3 && isOuterSolidEntity(it) }
                            .map { it.id }
                        // [缝份联动] 把选中裁片联动扩展到整片（同 owner 的对称镜像 + 同放码名的全部尺码），
                        // 这样缝份交换（实虚对换）后，所有关联尺码的缝份一起改，不必逐码操作。
                        val seedTargets: Set<Int> = if (selectedOuterPieceIds.isNotEmpty()) {
                            selectedOuterPieceIds.filter { it in outerIds }.toSet()
                        } else {
                            outerIds.toSet()
                        }
                        val targets = expandPieceIdsToLinkedGroup(current, seedTargets).filter { it in outerIds }.toSet()
                        if (targets.isEmpty()) {
                            statusText = "当前没有裁片可交换"
                            return
                        }
                        val nextEntities = current.entities.toMutableList()
                        var swapped = 0
                        for (pid in targets) {
                            val pieceIdx = nextIndicesById(nextEntities, pid)
                            if (pieceIdx < 0) continue
                            val piece = nextEntities[pieceIdx] as? DxfEntity.PolylineEntity ?: continue
                            val seamIdx = nextIndicesOf(current.entities, nextEntities, piece.id)
                            if (seamIdx < 0 || seamIdx == pieceIdx) continue
                            val seamEnt = nextEntities[seamIdx] as? DxfEntity.PolylineEntity ?: continue

                            val prior = seamSwapUndo[pid]
                            if (prior != null) {
                                // 换回：用完整实体快照精确还原（几何、线型、图层、归属全部复原）
                                nextEntities[pieceIdx] = prior.outline
                                nextEntities[seamIdx] = prior.seam
                                val restoreEdges = seamSwapEdgeUndo[pid]
                                if (restoreEdges != null && restoreEdges.isNotEmpty()) {
                                    pieceEdgeSeamsMm = pieceEdgeSeamsMm + (pid to restoreEdges)
                                } else {
                                    pieceEdgeSeamsMm = pieceEdgeSeamsMm - pid
                                }
                                seamSwapUndo.remove(pid)
                                seamSwapEdgeUndo.remove(pid)
                                swapped++
                            } else {
                                // 首次交换：保存两条线的完整快照，然后只互换角色属性，几何点保持不动
                                seamSwapUndo[pid] = SeamSwapRoleSnap(outline = piece, seam = seamEnt)
                                seamSwapEdgeUndo[pid] = pieceEdgeSeamsMm[pid] ?: emptyList()

                                // 新的裁片轮廓 = 原来那条内虚线：扶正为实线、非内部、净样图层。
                                // 关键：把它的 id 换成原轮廓的 pid（只换 id 标签，几何点原封不动），
                                // 这样裁片锚点 id 始终不变，边宽记录/选中/快照 key 全部无需迁移，
                                // 且外观形状（小圈仍小圈、大圈仍大圈）绝不改变。
                                val cleanOutlineLayer = updateLayerWithStyle(seamEnt.layer, PolylineLineStyle.SOLID)
                                    .replace("SEAM", "NET", ignoreCase = true)
                                    .replace("缝份", "净样")
                                val newPiece = seamEnt.copy(
                                    id = piece.id,
                                    isInternal = false,
                                    lineStyle = PolylineLineStyle.SOLID,
                                    layer = cleanOutlineLayer,
                                    ownerPieceId = piece.id
                                )
                                // 新的缝份线 = 原来那条外实线：改为虚线、内部线、PIECE_SEAM_DASH 图层，
                                // id 换成原虚线的 id，归属新轮廓(pid)
                                val newSeam = piece.copy(
                                    id = seamEnt.id,
                                    isInternal = true,
                                    lineStyle = PolylineLineStyle.DASHED,
                                    layer = "PIECE_SEAM_DASH",
                                    ownerPieceId = piece.id
                                )
                                nextEntities[pieceIdx] = newPiece
                                nextEntities[seamIdx] = newSeam

                                // 边宽取反：原“向内放(负)”变为新轮廓的“向外放(正)”，保证后续单边缝份连续
                                val old = pieceEdgeSeamsMm[pid]
                                if (old != null && old.isNotEmpty()) {
                                    pieceEdgeSeamsMm = pieceEdgeSeamsMm + (pid to old.map { -it })
                                } else {
                                    val inferred = inferPerEdgeWidthsMm(
                                        cleanClosedPolygonVertices(seamEnt.points),
                                        cleanClosedPolygonVertices(piece.points),
                                        currentUnit.mmFactor
                                    )
                                    if (inferred.isNotEmpty()) {
                                        pieceEdgeSeamsMm = pieceEdgeSeamsMm + (pid to inferred)
                                    }
                                }
                                swapped++
                            }
                        }
                        if (swapped == 0) {
                            statusText = "当前没有可交换的裁片，先用「选裁片」选中再点「缝份交换」"
                            return
                        }
                        val b = computeBounds(nextEntities)
                        val nextModel = current.copy(
                            entities = nextEntities.toList(),
                            minX = b[0], minY = b[1], maxX = b[2], maxY = b[3]
                        )
                        commitModelChange(nextModel)
                        // 轮廓锚点 id 未变，重建选中以刷新分组与旋转中心
                        rebuildPieceSelectionFromOuterIds(nextModel, selectedOuterPieceIds)
                        seamPickPieceId = -1
                        seamPickEdgeIdx = -1
                        statusText = "已互换 $swapped 个裁片的实线与虚线角色（形状不变）；再点一次可换回"
                    }

                    // ===== 放码：配对与点选 =====

                    /**
                     * 找到基准码多边形实体在各尺码下的"配对实体"：
                     * 同组各尺码实体列表按块展开顺序一一对应，取相同下标即可配对。
                     * 返回 (基准码, 其他尺码 -> 配对实体id)。
                     */
                    fun gradedPairEntities(polyId: Int): Pair<String, Map<String, Int>>? {
                        val m = model ?: return null
                        val ref = m.gradedIdMeta[polyId] ?: return null
                        val g = m.gradedGroups.firstOrNull { it.baseName == ref.baseName } ?: return null
                        val baseList = g.sizeEntityIds[ref.size] ?: return null
                        val k = baseList.indexOf(polyId)
                        if (k < 0) return null
                        val map = g.sizeEntityIds.filterKeys { it != ref.size }
                            .mapValues { (_, list) -> list.getOrElse(k) { -1 } }
                        return ref.size to map
                    }

                    /** 放码点击：点放码=选基准码裁片顶点；线放码=选基准码裁片边 */
                    fun handleGradeTap(tapWorld: Pt2D) {
                        val m = model ?: return
                        if (m.gradedGroups.isEmpty()) {
                            statusText = "当前不是全码放码文件（未识别到多尺码块结构）"
                            return
                        }
                        val tolUnit = 20f / currentUnit.mmFactor  // 约20mm点选容差
                        if (gradePointMode) {
                            var bestD = Float.MAX_VALUE
                            var bestEnt: DxfEntity.PolylineEntity? = null
                            var bestIdx = -1
                            for (ent in m.entities) {
                                if (ent !is DxfEntity.PolylineEntity || ent.points.size < 3) continue
                                if (gradedVisibleIds != null && ent.id !in gradedVisibleIds) continue
                                if (!isOuterSolidEntity(ent)) continue
                                ent.points.forEachIndexed { idx, p ->
                                    val d = hypot(tapWorld.x - p.x, tapWorld.y - p.y)
                                    if (d < bestD) {
                                        bestD = d
                                        bestEnt = ent
                                        bestIdx = idx
                                    }
                                }
                            }
                            val pe = bestEnt
                            if (pe == null || bestD > tolUnit) {
                                statusText = "点放码：请点选裁片轮廓上的控制点"
                                return
                            }
                            val pair = gradedPairEntities(pe.id)
                            if (pair == null) {
                                statusText = "该裁片没有可放码的配对数据"
                                return
                            }
                            gradeTargetPieceId = pe.id
                            gradeTargetPointIdx = bestIdx
                            // 预填：各码对应点相对基准点的实际偏移（与界面单位 currentUnit 一致）
                            val basePt = pe.points[bestIdx]
                            val inputs = mutableMapOf<String, Pair<String, String>>()
                            for ((size, entId) in pair.second) {
                                val se = m.entities.firstOrNull { it.id == entId } as? DxfEntity.PolylineEntity
                                if (se != null && bestIdx < se.points.size) {
                                    val sp = se.points[bestIdx]
                                    inputs[size] =
                                        String.format(Locale.US, "%.2f", (sp.x - basePt.x)) to
                                        String.format(Locale.US, "%.2f", (sp.y - basePt.y))
                                } else {
                                    inputs[size] = "0.00" to "0.00"
                                }
                            }
                            gradeSizeInputs = inputs
                            val pname = pieceInfoMap[pe.id]?.name ?: "裁片"
                            statusText = "点放码「$pname」第 ${bestIdx + 1} 点：输入各尺码 X/Y 档差后确定"
                            showGradePointDialog = true
                        } else if (gradeLineMode) {
                            var bestD = Float.MAX_VALUE
                            var bestEnt: DxfEntity.PolylineEntity? = null
                            var bestSeg = -1
                            for (ent in m.entities) {
                                if (ent !is DxfEntity.PolylineEntity || ent.points.size < 3) continue
                                if (gradedVisibleIds != null && ent.id !in gradedVisibleIds) continue
                                if (!isOuterSolidEntity(ent)) continue
                                val pts = ent.points
                                val nSeg = if (ent.closed) pts.size else pts.size - 1
                                for (s in 0 until nSeg) {
                                    val a = pts[s]
                                    val b = pts[(s + 1) % pts.size]
                                    val ex = b.x - a.x
                                    val ey = b.y - a.y
                                    val el2 = ex * ex + ey * ey
                                    if (el2 < 1e-12f) continue
                                    var t = ((tapWorld.x - a.x) * ex + (tapWorld.y - a.y) * ey) / el2
                                    t = t.coerceIn(0f, 1f)
                                    val px = a.x + ex * t
                                    val py = a.y + ey * t
                                    val d = hypot(tapWorld.x - px, tapWorld.y - py)
                                    if (d < bestD) {
                                        bestD = d
                                        bestEnt = ent
                                        bestSeg = s
                                    }
                                }
                            }
                            val pe = bestEnt
                            if (pe == null || bestD > tolUnit) {
                                statusText = "线放码：请点选裁片轮廓边"
                                return
                            }
                            val pair = gradedPairEntities(pe.id)
                            if (pair == null) {
                                statusText = "该裁片没有可放码的配对数据"
                                return
                            }
                            gradeTargetPieceId = pe.id
                            gradeTargetSegment = pe.id to bestSeg
                            // 预填：各码该边中点相对基准边的法向偏移（与界面单位 currentUnit 一致，外正内负）
                            val a = pe.points[bestSeg]
                            val bIdx = (bestSeg + 1) % pe.points.size
                            val b = pe.points[bIdx]
                            val c = polygonCentroid(cleanClosedPolygonVertices(pe.points))
                            val ex = b.x - a.x
                            val ey = b.y - a.y
                            val el = hypot(ex, ey).takeIf { it > 1e-6f } ?: 1f
                            var nx = ey / el
                            var ny = -ex / el
                            val mx = (a.x + b.x) * 0.5f - c.x
                            val my = (a.y + b.y) * 0.5f - c.y
                            if (nx * mx + ny * my < 0f) {
                                nx = -nx; ny = -ny
                            }
                            val inputs = mutableMapOf<String, Pair<String, String>>()
                            for ((size, entId) in pair.second) {
                                val se = m.entities.firstOrNull { it.id == entId } as? DxfEntity.PolylineEntity
                                if (se != null && bestSeg < se.points.size) {
                                    val sn = se.points.size
                                    val sa = se.points[bestSeg % sn]
                                    val sb = se.points[(bestSeg + 1) % sn]
                                    val off = ((sa.x + sb.x) * 0.5f - (a.x + b.x) * 0.5f) * nx +
                                        ((sa.y + sb.y) * 0.5f - (a.y + b.y) * 0.5f) * ny
                                    inputs[size] = String.format(Locale.US, "%.2f", off) to "0"
                                } else {
                                    inputs[size] = "0.00" to "0"
                                }
                            }
                            gradeSizeInputs = inputs
                            val pname = pieceInfoMap[pe.id]?.name ?: "裁片"
                            statusText = "线放码「$pname」第 ${bestSeg + 1} 边：输入各尺码垂直放码量（外正内负）"
                            showGradeLineDialog = true
                        }
                    }

                    /** 应用点放码：把各码对应顶点移动到 基准点+档差 */
                    fun applyGradePointOffsets() {
                        val m = model ?: return
                        val poly = m.entities.firstOrNull { it.id == gradeTargetPieceId } as? DxfEntity.PolylineEntity ?: return
                        val idx = gradeTargetPointIdx
                        if (idx < 0 || idx >= poly.points.size) return
                        val pair = gradedPairEntities(poly.id) ?: return
                        val basePt = poly.points[idx]
                        val updates = mutableListOf<DxfEntity>()
                        for ((size, entId) in pair.second) {
                            if (entId < 0) continue
                            val se = m.entities.firstOrNull { it.id == entId } as? DxfEntity.PolylineEntity ?: continue
                            if (idx >= se.points.size) continue
                            val inp = gradeSizeInputs[size] ?: continue
                            // 档差输入框单位已跟随 currentUnit，坐标本身也以 currentUnit 为单位，直接相加
                            val dx = inp.first.trim().toFloatOrNull() ?: 0f
                            val dy = inp.second.trim().toFloatOrNull() ?: 0f
                            val newPts = se.points.toMutableList()
                            newPts[idx] = Pt2D(basePt.x + dx, basePt.y + dy)
                            updates.add(se.copy(points = newPts))
                        }
                        if (updates.isEmpty()) {
                            statusText = "点放码：没有可更新的尺码"
                            return
                        }
                        val idMap = updates.associateBy { it.id }
                        commitModelChange(
                            m.copy(entities = m.entities.map { idMap[it.id] ?: it })
                        )
                        showGradePointDialog = false
                        gradePointMode = false
                        statusText = "点放码完成：已按档差更新 ${updates.size} 个尺码"
                    }

                    /** 应用线放码：把各码对应边沿自身法线移动输入量（外正内负） */
                    fun applyGradeLineOffsets() {
                        val m = model ?: return
                        val seg = gradeTargetSegment ?: return
                        val poly = m.entities.firstOrNull { it.id == seg.first } as? DxfEntity.PolylineEntity ?: return
                        val basePts = poly.points
                        if (basePts.size < 3) return
                        val c = polygonCentroid(cleanClosedPolygonVertices(basePts))
                        val updates = mutableListOf<DxfEntity>()
                        for ((size, entId) in gradedPairEntities(poly.id)?.second ?: emptyMap()) {
                            if (entId < 0) continue
                            val se = m.entities.firstOrNull { it.id == entId } as? DxfEntity.PolylineEntity ?: continue
                            if (se.points.size < 3) continue
                            // 档差单位已跟随 currentUnit，与坐标单位一致，直接使用
                            val delta = gradeSizeInputs[size]?.first?.trim()?.toFloatOrNull() ?: 0f
                            val sp = se.points
                            val sn = sp.size
                            val i0 = seg.second % sn
                            val i1 = (seg.second + 1) % sn
                            val sa = sp[i0]
                            val sb = sp[i1]
                            val sex = sb.x - sa.x
                            val sey = sb.y - sa.y
                            val sel = hypot(sex, sey).takeIf { it > 1e-6f } ?: 1f
                            var snx = sey / sel
                            var sny = -sex / sel
                            val smx = (sa.x + sb.x) * 0.5f - c.x
                            val smy = (sa.y + sb.y) * 0.5f - c.y
                            if (snx * smx + sny * smy < 0f) {
                                snx = -snx; sny = -sny
                            }
                            val newPts = sp.toMutableList()
                            newPts[i0] = Pt2D(sa.x + snx * delta, sa.y + sny * delta)
                            newPts[i1] = Pt2D(sb.x + snx * delta, sb.y + sny * delta)
                            updates.add(se.copy(points = newPts))
                        }
                        if (updates.isEmpty()) {
                            statusText = "线放码：没有可更新的尺码"
                            return
                        }
                        val idMap = updates.associateBy { it.id }
                        commitModelChange(
                            m.copy(entities = m.entities.map { idMap[it.id] ?: it })
                        )
                        showGradeLineDialog = false
                        gradeLineMode = false
                        statusText = "线放码完成：已按放码量更新 ${updates.size} 个尺码"
                    }

                    /** 裁片信息弹窗确定：保存名称/尺码/面料/数量/左右片/布纹线 */
                    fun applyPieceInfoEdit() {
                        val pid = editPieceInfoId
                        if (pid < 0) return
                        val old = pieceInfoMap[pid] ?: PieceInfo()
                        val newInfo = old.copy(
                            name = editPieceName.trim(),
                            size = editPieceSize.trim(),
                            fabric = editPieceFabric.trim(),
                            qty = editPieceQty.trim().toIntOrNull()?.coerceIn(1, 9999) ?: 1,
                            pairFlip = editPiecePairFlip,
                            pairCount = editPiecePairCount.trim().toIntOrNull()?.coerceIn(1, 99) ?: 2,
                            grainMode = editPieceGrainMode,
                            grainAngleDeg = editPieceGrainAngle.trim().toFloatOrNull()?.coerceIn(-360f, 360f) ?: 0f
                        )
                        pieceInfoMap = pieceInfoMap + (pid to newInfo)
                        showPieceInfoDialog = false
                        statusText = "裁片信息已更新：${newInfo.name.ifEmpty { "裁片" }}×${newInfo.qty}片"
                    }

                    /** 双击裁片：打开裁片信息编辑弹窗（名称/尺码/面料/数量/布纹线） */
                    fun openPieceInfoDialog(pieceId: Int) {
                        val info = pieceInfoMap[pieceId] ?: PieceInfo()
                        editPieceInfoId = pieceId
                        editPieceName = info.name
                        editPieceSize = info.size
                        editPieceFabric = info.fabric
                        editPieceQty = info.qty.toString()
                        editPiecePairFlip = info.pairFlip
                        editPiecePairCount = info.pairCount.toString()
                        editPieceGrainMode = info.grainMode
                        editPieceGrainAngle = String.format(Locale.US, "%.0f", info.grainAngleDeg)
                        showPieceInfoDialog = true
                    }

                    /**
                     * 导入成功后初始化全码放码与裁片信息：
                     * 1) 全码文件：设置基准码（有M用M，否则取中间码），按块名自动填裁片名/尺码；
                     * 2) 单码文件：也尽力从 DXF 文字（Piece Name: xxx / SIZE: xxx）提取裁片信息。
                     */
                    fun initGradedAndPieceInfo(m: DxfModel) {
                        // --- 全码：基准码 + 裁片信息 ---
                        // 基码由解析阶段 detectBaseSizeFromBlocks 从原始块固化（那时 metadata 文字尚未被过滤）。
                        // 注意：不能在 m.entities 上找 SIZE 文字——全码块的这些文字已在拼接时被过滤，
                        // 若退回默认 M 会导致基码错误（用户样本正确基码是 L）。
                        gradedBaseSize = m.detectedBaseSize ?: if (m.sizeOrder.isNotEmpty()) {
                            if ("M" in m.sizeOrder) "M" else m.sizeOrder[m.sizeOrder.size / 2]
                        } else null
                        val infos = mutableMapOf<Int, PieceInfo>()
                        if (m.gradedGroups.isNotEmpty()) {
                            val entityById = m.entities.associateBy { it.id } // O(1) 查表，避免逐实体线性扫描
                            for (g in m.gradedGroups) {
                                for ((size, ids) in g.sizeEntityIds) {
                                    // 该码该裁片的外轮廓实体（最大闭合多边形）作为信息挂载点
                                    val outer = ids.mapNotNull { id ->
                                        entityById[id] as? DxfEntity.PolylineEntity
                                    }.filter { it.points.size >= 3 && isPieceOuter(it, m.entities) }
                                        .maxByOrNull { polygonAreaAbs(it.points) }
                                    if (outer != null) {
                                        // 数量、面料来自原纸版（块名/元数据已固化）；默认布纹线模式=原纸版
                                        val q = m.pieceQtyByName[g.baseName] ?: 1
                                        val fab = m.pieceFabricByName[g.baseName] ?: ""
                                        infos[outer.id] = PieceInfo(name = g.baseName, size = size, fabric = fab, qty = q)
                                    }
                                }
                            }
                        }
                        // --- 尽力从导入文字提取裁片名/尺码/面料（两者结合策略）---
                        val texts = m.entities.filterIsInstance<DxfEntity.TextEntity>()
                        for (ent in m.entities) {
                            if (ent !is DxfEntity.PolylineEntity || ent.points.size < 3 || !isPieceOuter(ent, m.entities)) continue
                            if (infos.containsKey(ent.id)) continue
                            val c = polygonCentroid(cleanClosedPolygonVertices(ent.points))
                            var nm = ""; var sz = ""; var fab = ""; var qty = 1
                            var pairFlip = false; var pairCount = 2
                            val qtyRe = Regex("Quantity\\s*[:：]\\s*(\\d+)", RegexOption.IGNORE_CASE)
                            texts.forEach { te ->
                                val t = te.text.trim()
                                val d = hypot(te.position.x - c.x, te.position.y - c.y)
                                val tol = max(polyDiagonal(ent.points) * 0.6f, 50f)
                                if (d <= tol) {
                                    val nameM = Regex("Piece\\s*Name\\s*[:：]\\s*(.+)", RegexOption.IGNORE_CASE).find(t)
                                    val sizeM = Regex("SIZE\\s*[:：]\\s*(\\S+)", RegexOption.IGNORE_CASE).find(t)
                                    val fabM = Regex("(Fabric|Material)\\s*[:：]\\s*(.+)", RegexOption.IGNORE_CASE).find(t)
                                    val qtyM = qtyRe.find(t)
                                    val pairM = Regex("PairFlip\\s*[:：]\\s*(\\d+)", RegexOption.IGNORE_CASE).find(t)
                                    if (nameM != null) nm = nameM.groupValues[1].trim()
                                    if (sizeM != null) sz = sizeM.groupValues[1].trim()
                                    if (fabM != null) fab = fabM.groupValues[2].trim()
                                    if (qtyM != null) qty = qtyM.groupValues[1].toIntOrNull()?.coerceIn(1, 9999) ?: 1
                                    if (pairM != null) { pairFlip = true; pairCount = pairM.groupValues[1].toIntOrNull()?.coerceIn(1, 99) ?: 2 }
                                }
                            }
                            if (nm.isNotEmpty() || sz.isNotEmpty() || fab.isNotEmpty() || pairFlip) {
                                infos[ent.id] = PieceInfo(name = nm, size = sz, fabric = fab, qty = qty,
                                    pairFlip = pairFlip, pairCount = pairCount)
                            }
                        }
                        pieceInfoMap = infos
                    }

                    /**
                     * 导入 DXF 后的“一次性”缝份角色转换（弹窗确认时调用）：
                     * 对所有裁片把 [外圈实线 → 缝份虚线]、[内圈虚线 → 裁片实线轮廓]。
                     * 与 swapSeamWithOutlineForTargets 的“首次互换”完全一致：只换角色属性、
                     * 几何点原封不动；同时写入快照，故仍可用“缝份交换”按钮再点换回。
                     */
                    fun convertImportedSeamsRoles() {
                        val current = model ?: return
                        val outerIds = current.entities.filterIsInstance<DxfEntity.PolylineEntity>()
                            .filter { it.points.size >= 3 && isPieceOuter(it, current.entities) }
                            .map { it.id }
                        if (outerIds.isEmpty()) {
                            statusText = "未检测到可转换的裁片轮廓"
                            return
                        }
                        val nextEntities = current.entities.toMutableList()
                        var swapped = 0
                        for (pid in outerIds) {
                            val pieceIdx = nextIndicesById(nextEntities, pid)
                            if (pieceIdx < 0) continue
                            val piece = nextEntities[pieceIdx] as? DxfEntity.PolylineEntity ?: continue
                            val seamIdx = nextIndicesOf(current.entities, nextEntities, piece.id)
                            if (seamIdx < 0 || seamIdx == pieceIdx) continue
                            val seamEnt = nextEntities[seamIdx] as? DxfEntity.PolylineEntity ?: continue
                            if (seamSwapUndo.containsKey(pid)) continue // 已换过则跳过

                            seamSwapUndo[pid] = SeamSwapRoleSnap(outline = piece, seam = seamEnt)
                            seamSwapEdgeUndo[pid] = pieceEdgeSeamsMm[pid] ?: emptyList()

                            val cleanOutlineLayer = updateLayerWithStyle(seamEnt.layer, PolylineLineStyle.SOLID)
                                .replace("SEAM", "NET", ignoreCase = true)
                                .replace("缝份", "净样")
                            val newPiece = seamEnt.copy(
                                id = piece.id,
                                isInternal = false,
                                lineStyle = PolylineLineStyle.SOLID,
                                layer = cleanOutlineLayer,
                                ownerPieceId = piece.id
                            )
                            val newSeam = piece.copy(
                                id = seamEnt.id,
                                isInternal = true,
                                lineStyle = PolylineLineStyle.DASHED,
                                layer = "PIECE_SEAM_DASH",
                                ownerPieceId = piece.id
                            )
                            nextEntities[pieceIdx] = newPiece
                            nextEntities[seamIdx] = newSeam

                            val old = pieceEdgeSeamsMm[pid]
                            if (old != null && old.isNotEmpty()) {
                                pieceEdgeSeamsMm = pieceEdgeSeamsMm + (pid to old.map { -it })
                            } else {
                                val inferred = inferPerEdgeWidthsMm(
                                    cleanClosedPolygonVertices(seamEnt.points),
                                    cleanClosedPolygonVertices(piece.points),
                                    currentUnit.mmFactor
                                )
                                if (inferred.isNotEmpty()) {
                                    pieceEdgeSeamsMm = pieceEdgeSeamsMm + (pid to inferred)
                                }
                            }
                            swapped++
                        }
                        if (swapped == 0) {
                            statusText = "未检测到「外实线+内虚线」成对出现的裁片，无需转换"
                            return
                        }
                        val b = computeBounds(nextEntities)
                        val nextModel = current.copy(
                            entities = nextEntities.toList(),
                            minX = b[0], minY = b[1], maxX = b[2], maxY = b[3]
                        )
                        commitModelChange(nextModel)
                        rebuildPieceSelectionFromOuterIds(nextModel, emptySet())
                        seamPickPieceId = -1
                        seamPickEdgeIdx = -1
                        statusText = "导入转换完成：已将 $swapped 个裁片的外实线设为缝份、内线设为轮廓（形状不变）"
                    }

                    /**
                     * 全码文件的裁片轮廓升级：
                     * 有些全码 DXF 每个码的轮廓线全部是虚线（毛样画法），isOuterSolidEntity 判不出裁片，
                     * 导致"没有实线认为不是裁片"。这里对每个放码组（同名裁片）的每个尺码：
                     * 若该码内没有任何实线外轮廓，就把该码最大的闭合多段线升级为实线外轮廓（形状不变）。
                     * 在 initGradedAndPieceInfo 之前调用，保证全码也能识别出裁片并挂上信息。
                     */
                    fun promoteGradedPieceOutlines() {
                        val current0 = model ?: return
                        if (current0.gradedGroups.isEmpty()) return
                        val replace = mutableMapOf<Int, DxfEntity.PolylineEntity>()
                        val entityById = current0.entities.associateBy { it.id } // O(1) 查表
                        for (g in current0.gradedGroups) {
                            for ((size, ids) in g.sizeEntityIds) {
                                val ents = ids.mapNotNull { entityById[it] }
                                val hasSolidOuter = ents.any { e ->
                                    e is DxfEntity.PolylineEntity && e.points.size >= 3 && isPieceOuter(e, current0.entities)
                                }
                                if (hasSolidOuter) continue
                                val best = ents.filterIsInstance<DxfEntity.PolylineEntity>()
                                    .filter { it.points.size >= 3 && it.closed }
                                    .maxByOrNull { polygonAreaAbs(it.points) } ?: continue
                                replace[best.id] = best.copy(
                                    lineStyle = PolylineLineStyle.SOLID,
                                    isInternal = false,
                                    ownerPieceId = best.id
                                )
                            }
                        }
                        if (replace.isEmpty()) return
                        val nextEntities = current0.entities.map { replace[it.id] ?: it }
                        val b = computeBounds(nextEntities)
                        val nextModel = current0.copy(
                            entities = nextEntities,
                            minX = b[0], minY = b[1], maxX = b[2], maxY = b[3]
                        )
                        commitModelChange(nextModel)
                        statusText = "全码识别：已把 ${replace.size} 个虚线轮廓升级为裁片实线"
                    }

                    // 缝份跟随实线：实线轮廓被拖动/加减点后，自动按当前轮廓重算缝份，
                    // 静默提交（不额外压撤销栈），一次撤销即可回到改动前状态
                    LaunchedEffect(seamDirtyPieceIds) {
                        val ids = seamDirtyPieceIds
                        if (ids.isEmpty()) return@LaunchedEffect
                        seamDirtyPieceIds = emptySet()
                        for (pid in ids) {
                            val cur = model
                            if (cur == null) break
                            val piece = cur.entities.firstOrNull { it.id == pid }
                                as? DxfEntity.PolylineEntity ?: continue
                            val widths = pieceEdgeSeamsMm[pid] ?: continue
                            val n = seamCanonicalPoly(piece.points).size
                            if (n < 3) continue
                            val synced = if (widths.size == n) widths else resamplePerEdgeWidths(widths, n)
                            pieceEdgeSeamsMm = pieceEdgeSeamsMm + (pid to synced)
                            rebuildUnifiedConnectedSeamForPiece(piece, synced, "", silent = true)
                        }
                    }

                    fun selectedTextEntity(): DxfEntity.TextEntity? {
                        val cur = model ?: return null
                        return cur.entities.firstOrNull { it.id == selectedId } as? DxfEntity.TextEntity
                    }

                    fun openTextPropDialog(textEnt: DxfEntity.TextEntity) {
                        propTextId = textEnt.id
                        propTextColorPreset = {
                            val argb = textEnt.colorArgb
                            if (argb == null) {
                                DrawColorPreset.YELLOW
                            } else {
                                val r = (argb shr 16) and 0xFF
                                val g = (argb shr 8) and 0xFF
                                val b = argb and 0xFF
                                DrawColorPreset.entries.minByOrNull {
                                    val cr = (it.color.toArgb() shr 16) and 0xFF
                                    val cg = (it.color.toArgb() shr 8) and 0xFF
                                    val cb = it.color.toArgb() and 0xFF
                                    val dr = cr - r
                                    val dg = cg - g
                                    val db = cb - b
                                    dr * dr + dg * dg + db * db
                                } ?: DrawColorPreset.YELLOW
                            }
                        }()
                        propTextHeightInput = String.format(Locale.US, "%.2f", textEnt.height)
                        propTextRotInput = String.format(Locale.US, "%.0f", textEnt.rotationDeg)
                        propTextContentInput = textEnt.text
                        showTextPropDialog = true
                    }

                    /** 复制文字实体：在原地右下方偏移一个字高，归属同一裁片 */
                    fun copyTextEntity(textId: Int) {
                        val cur = model ?: return
                        val src = cur.entities.firstOrNull { it.id == textId } as? DxfEntity.TextEntity ?: return
                        val gap = max(src.height * 1.6f, src.height + 0.2f)
                        val copy = src.copy(
                            id = nextEntityId++,
                            position = Pt2D(src.position.x + gap, src.position.y - gap),
                            userText = true
                        )
                        commitModelChange(cur.copy(entities = cur.entities + copy))
                        selectedId = copy.id
                        showTexts = true
                        statusText = "已复制文字，双击文字可编辑/移动"
                    }

                    fun updateTextEntity(
                        textId: Int,
                        newContent: String? = null,
                        newColor: DrawColorPreset? = null,
                        newHeight: Float? = null,
                        newRot: Float? = null,
                        newPosition: Pt2D? = null,
                        newOwnerPieceId: Int? = null
                    ) {
                        val cur = model ?: return
                        val target = cur.entities.firstOrNull {
                            it.id == textId && it is DxfEntity.TextEntity
                        } as? DxfEntity.TextEntity ?: return
                        val updated = target.copy(
                            text = newContent ?: target.text,
                            colorArgb = newColor?.color?.toArgb() ?: target.colorArgb,
                            dxfColorIndex = newColor?.dxfColorIndex ?: target.dxfColorIndex,
                            height = newHeight ?: target.height,
                            rotationDeg = newRot ?: target.rotationDeg,
                            position = newPosition ?: target.position,
                            ownerPieceId = newOwnerPieceId ?: target.ownerPieceId,
                            userText = true
                        )
                        commitModelChange(cur.copy(entities = cur.entities.map { if (it.id == textId) updated else it }))
                        showTexts = true
                        selectedId = textId
                    }

                    fun deleteTextEntity(textId: Int) {
                        val cur = model ?: return
                        val nextModel = cur.copy(entities = cur.entities.filterNot { it.id == textId })
                        commitModelChange(nextModel)
                        if (selectedId == textId) selectedId = -1
                        statusText = "已删除文字"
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
                        pieceEdgeSeamsMm = pieceEdgeSeamsMm - toDelete
                        selectedId = -1
                        selectedOuterPieceIds = emptySet()
                        lockedPieceGroupIds = emptySet()
                        transformPivot = null
                        alignPickMode = false
                        alignPts = emptyList()
                        pointToPointPts = emptyList()
                        statusText = "已删除选定裁片（共 ${toDelete.size} 项）"
                    }

                    fun finishCurrentDrawing() {
                        val current = model ?: return
                        val defaultZipEntry = zipSession?.entries?.firstOrNull { it.parsedAsText }?.name
                        if (activeTool == CanvasTool.POINT_LINE_TOOL && activeLineSubMode == LineToolSubMode.POLYLINE && drawPoints.size >= 2) {
                            val assignedPieceId = findContainingPieceIdForPoints(drawPoints, current.entities)
                            val chosenStyle = activePolylineLineStyle
                            val newPoly = DxfEntity.PolylineEntity(
                                id = nextEntityId++,
                                layer = buildStyleLayerName("CUSTOM_LINE", chosenStyle),
                                points = drawPoints,
                                closed = false,
                                isInternal = chosenStyle == PolylineLineStyle.DASHED,
                                colorArgb = activeColorPreset.color.toArgb(),
                                dxfColorIndex = activeColorPreset.dxfColorIndex,
                                controlPoints = drawPoints,
                                arcControlFlags = List(drawPoints.size) { false },
                                isSmoothArc = false,
                                sourceZipEntry = defaultZipEntry,
                                lineStyle = chosenStyle,
                                strokeWidthPx = activeLineThickness.pxWidth,
                                ownerPieceId = assignedPieceId
                            )
                            commitModelChange(current.copy(entities = current.entities + newPoly))
                            selectedId = newPoly.id
                            activeLineSubMode = LineToolSubMode.SELECT_LINE
                            pendingPolylineStartA = null
                            pendingPolylineStartB = null
                            pendingPolylineDist = null
                            statusText = "已添加${chosenStyle.label}(${drawPoints.size}点)，已切回选择线"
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
                                val p2 = Pt2D(anchor.x + signX * max(len, 0.5f), anchor.y + signY * max(wid, 0.5f))
                                buildRectanglePoints(anchor, p2)
                            }
                            PieceToolSubMode.PIECE_CIRCLE -> {
                                val r = circleRadius?.let { abs(it) } ?: hypot(dirEnd.x - anchor.x, dirEnd.y - anchor.y)
                                buildRegularPolygonPoints(anchor, max(r, 0.5f), 48, 0.0)
                            }
                            PieceToolSubMode.PIECE_POLYGON -> {
                                val r = circleRadius?.let { abs(it) } ?: hypot(dirEnd.x - anchor.x, dirEnd.y - anchor.y)
                                val sides = polySides.coerceIn(3, 64)
                                val startAng = if (hypot(dirEnd.x - anchor.x, dirEnd.y - anchor.y) > 1e-3f) {
                                    atan2((dirEnd.y - anchor.y).toDouble(), (dirEnd.x - anchor.x).toDouble())
                                } else {
                                    -PI / 2.0
                                }
                                buildRegularPolygonPoints(anchor, max(r, 0.5f), sides, startAng)
                            }
                            else -> return
                        }

                        if (doesPolygonOverlapExistingPieces(outerPts, current.entities)) {
                            statusText = "新建裁片只能在空白区域操作"
                            return
                        }

                        val seamOffsetUnit = seamAllowanceMm / currentUnit.mmFactor
                        val foldThresholdUnit = SEAM_FOLDBACK_MM / currentUnit.mmFactor
                        val rawSeamPts = offsetClosedPolygonOutward(outerPts, seamOffsetUnit, foldThresholdUnit)
                        val seamPts = if (rawSeamPts.size >= 3) rawSeamPts else outerPts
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
                        val spanX = max(pb[2] - pb[0], 0.5f)
                        val grainMargin = spanX * 0.18f
                        val grainStart = Pt2D(pb[0] + grainMargin, midY)
                        val grainEnd = Pt2D(pb[2] - grainMargin, midY)

                        val pieceId = nextEntityId++
                        val shapeCenterPt = if (pieceSubMode == PieceToolSubMode.PIECE_CIRCLE || pieceSubMode == PieceToolSubMode.PIECE_POLYGON) {
                            anchor
                        } else {
                            null
                        }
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
                            centerPoint = shapeCenterPt,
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
                        pieceEdgeSeamsMm = pieceEdgeSeamsMm + (pieceId to List(outerPts.size) { seamAllowanceMm })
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
                        val current = model
                        val target = current?.entities?.firstOrNull { it.id == selectedId }
                        // 镂空线固定为实线：点「实线」时拒绝；点「虚线」时允许改成虚线，
                        // 改成虚线后 isInnerHoleLine 不再成立，镂空自动取消、颜色也可再改。
                        if (target != null && current != null && isInnerHoleLine(target, current.entities)
                            && style == PolylineLineStyle.SOLID
                        ) {
                            statusText = "镂空线固定为实线；点「虚线」可取消镂空"
                            return
                        }
                        if (target != null && isSeamEntity(target)) {
                            statusText = "缝份线固定为虚线，不可更改线型"
                            return
                        }
                        activePolylineLineStyle = style
                        if (current == null || target == null) return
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
                        statusText = "已将线型设为: ${style.label}"
                    }

                    fun applyLineColorToSelectedEntity(preset: DrawColorPreset) {
                        val current = model ?: return
                        val target = current.entities.firstOrNull { it.id == selectedId } ?: return
                        if (isInnerHoleLine(target, current.entities)) {
                            statusText = "镂空线固定为红色，不可更改颜色"
                            return
                        }
                        activeColorPreset = preset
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
                        activeLineSubMode = LineToolSubMode.SELECT_LINE
                        statusText = "已删除选中线条"
                    }

                    /**
                     * 复制线：把当前选中的线/点线工具图元整体复制 count 份，按 dx/dy 偏移。
                     * 新实体分配新 id，几何形状完全不变，归属到同一裁片。
                     */
                    fun copySelectedLine(dx: Float, dy: Float, count: Int) {
                        val current = model ?: return
                        if (selectedId < 0) {
                            statusText = "请先选一条线再复制"
                            return
                        }
                        val src = current.entities.firstOrNull { it.id == selectedId } ?: return
                        // [按段复制] 用户定义：两个端点间就是一条整线。点线工具选中折线的某一段时，
                        // 只把那一段（相邻两端点）作为一条新线段复制，而不是整条折线/整个周长。
                        // 非点线工具、非折线、或没有有效段索引时，复制整条实体（保持原行为）。
                        val segValid = src is DxfEntity.PolylineEntity &&
                            (selectedSegIndex in 0 until src.points.size - 1 ||
                                (src.closed && selectedSegIndex == src.points.size - 1))
                        val base: DxfEntity = if (
                            activeTool == CanvasTool.POINT_LINE_TOOL &&
                            activeLineSubMode == LineToolSubMode.SELECT_LINE &&
                            segValid && src is DxfEntity.PolylineEntity
                        ) {
                            val p1 = src.points[selectedSegIndex]
                            val p2 = src.points[(selectedSegIndex + 1) % src.points.size]
                            DxfEntity.LineEntity(
                                id = nextEntityId++,
                                layer = src.layer,
                                start = p1,
                                end = p2,
                                isInternal = src.isInternal,
                                colorArgb = src.colorArgb,
                                dxfColorIndex = src.dxfColorIndex,
                                sourceZipEntry = src.sourceZipEntry,
                                lineStyle = src.lineStyle,
                                strokeWidthPx = src.strokeWidthPx,
                                ownerPieceId = src.ownerPieceId
                            )
                        } else src
                        val n = count.coerceIn(1, 999)
                        val added = mutableListOf<DxfEntity>()
                        var lastId = -1
                        for (k in 1..n) {
                            val moved = transformEntity(
                                base, dx = dx * k, dy = dy * k, pivot = Pt2D(0f, 0f), angleDeg = 0f
                            )
                            val newId = nextEntityId++
                            lastId = newId
                            val copy: DxfEntity = when (moved) {
                                is DxfEntity.LineEntity -> moved.copy(id = newId)
                                is DxfEntity.PolylineEntity -> moved.copy(id = newId)
                                is DxfEntity.CircleEntity -> moved.copy(id = newId)
                                is DxfEntity.ArcEntity -> moved.copy(id = newId)
                                is DxfEntity.TextEntity -> moved.copy(id = newId, userText = true)
                            }
                            added.add(copy)
                        }
                        val b = computeBounds(current.entities + added)
                        commitModelChange(current.copy(
                            entities = current.entities + added,
                            minX = b[0], minY = b[1], maxX = b[2], maxY = b[3]
                        ))
                        selectedId = lastId
                        selectedSegIndex = -1
                        statusText = "已复制线段 $n 份（相邻两端点间一条整线，偏移 ΔX=$dx, ΔY=$dy）"
                    }

                    /**
                     * 复制裁片：把选中的裁片整组（外轮廓 + 缝份 + 内部线）复制 count 份，
                     * 按 dx/dy 逐份递增偏移，分配全新 id 并重建组内 owner 归属，内线随新片一起走。
                     * [复制不联动] 不写入放码联动元数据，复制出的新片与原片相互独立、不再联动调整。原裁片保留。
                     */
                    fun copySelectedPieces(dx: Float, dy: Float, count: Int) {
                        val current = model ?: return
                        val seedIds: Set<Int> = when {
                            lockedPieceGroupIds.isNotEmpty() -> lockedPieceGroupIds
                            selectedOuterPieceIds.isNotEmpty() -> selectedOuterPieceIds
                            selectedId >= 0 -> setOf(selectedId)
                            else -> emptySet()
                        }
                        if (seedIds.isEmpty()) {
                            statusText = "请先选裁片再复制"
                            return
                        }
                        // 展开到整片、全码联动组
                        val groupIds = LinkedHashSet<Int>()
                        seedIds.forEach { sid ->
                            val anchor = current.entities.firstOrNull { it.id == sid } ?: return@forEach
                            groupIds.addAll(expandPieceIdsToLinkedGroup(current, collectPieceGroupIds(current.entities, anchor)))
                        }
                        if (groupIds.isEmpty()) {
                            statusText = "未找到可复制的裁片实体"
                            return
                        }
                        val groupEnts = current.entities.filter { it.id in groupIds }
                        // 新裁片锚点：优先取组内第一个实线外轮廓
                        val newOuterId = groupEnts.firstOrNull { isOuterSolidEntity(it) }?.id
                            ?: groupEnts.first().id
                        val n = count.coerceIn(1, 999)
                        val added = mutableListOf<DxfEntity>()
                        var lastOuterNewId = -1
                        for (k in 1..n) {
                            val idMap = HashMap<Int, Int>()
                            groupEnts.forEach { idMap[it.id] = nextEntityId++ }
                            groupEnts.forEach { ent ->
                                val moved = transformEntity(
                                    ent, dx = dx * k, dy = dy * k, pivot = Pt2D(0f, 0f), angleDeg = 0f
                                )
                                val nid = idMap[ent.id]!!
                                // 内线/缝份的 owner 重映射到新片锚点，保证内线跟着裁片走；
                                // 但不再复制 gradedIdMeta/gradedGroups，复制出的新片与原片互不联动。
                                val newOwner = ent.ownerPieceId?.let { idMap[it] ?: idMap[newOuterId] } ?: idMap[newOuterId]
                                val withNewId = when (moved) {
                                    is DxfEntity.LineEntity -> moved.copy(id = nid)
                                    is DxfEntity.PolylineEntity -> moved.copy(id = nid)
                                    is DxfEntity.CircleEntity -> moved.copy(id = nid)
                                    is DxfEntity.ArcEntity -> moved.copy(id = nid)
                                    is DxfEntity.TextEntity -> moved.copy(id = nid, userText = true)
                                }
                                added.add(withOwnerPieceId(withNewId, newOwner))
                            }
                            lastOuterNewId = idMap[newOuterId] ?: -1
                        }
                        val merged = current.entities + added
                        val b = computeBounds(merged)
                        // [复制不联动] gradedIdMeta/gradedGroups 保持原样（不并入新片元数据）
                        commitModelChange(current.copy(
                            entities = merged,
                            minX = b[0], minY = b[1], maxX = b[2], maxY = b[3]
                        ))
                        allInitialEntities = merged.associateBy { it.id }
                        selectedId = lastOuterNewId
                        selectedOuterPieceIds = setOfNotNull(lastOuterNewId)
                        lockedPieceGroupIds = emptySet()
                        statusText = "已复制裁片 $n 份（共 ${added.size} 个图元，形状不变，偏移 ΔX=$dx, ΔY=$dy）"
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

                    fun handleTapAddControlPoint(tapWorld: Pt2D, hitToleranceWorld: Float) {
                        val current = model ?: return
                        val pendingDist = pendingAddPointDist
                        val pendingEp = pendingAddPointEndpoint

                        if (pendingDist != null) {
                            if (pendingEp == null) {
                                val (snappedEp, hitEp) = snapOntoEndpointsOnly(tapWorld, current.entities, hitToleranceWorld * 2.2f)
                                if (!hitEp) {
                                    statusText = "请点选要开始计算的端点"
                                    return
                                }
                                pendingAddPointEndpoint = snappedEp
                                snappedPoint = snappedEp
                                statusText = "已选起始端点，请点选需要加点的线"
                                return
                            } else {
                                val targetEnt = current.entities.firstOrNull { it.id == selectedId }
                                    ?: findNearestSegment(tapWorld, current.entities, hitToleranceWorld * 2.0f)
                                        ?.let { seg -> current.entities.firstOrNull { it.id == seg.entityId } }
                                if (targetEnt == null) {
                                    statusText = "未点中需要加点的线"
                                    return
                                }
                                val computedPt = walkAlongEntityFromEndpointByDistance(targetEnt, pendingEp, pendingDist)
                                    ?: walkAlongPieceContourFromEndpoint(pendingEp, pendingDist, current.entities)
                                    ?: run {
                                        val dx = tapWorld.x - pendingEp.x
                                        val dy = tapWorld.y - pendingEp.y
                                        val len = hypot(dx, dy)
                                        if (len > 1e-4f) Pt2D(pendingEp.x + (dx / len) * abs(pendingDist), pendingEp.y + (dy / len) * abs(pendingDist))
                                        else Pt2D(pendingEp.x + abs(pendingDist), pendingEp.y)
                                    }
                                val inserted = insertPointAlongEntityAtTap(targetEnt, computedPt, nextEntityId)
                                if (inserted != null) {
                                    val (updatedEnt, newIdx) = inserted
                                    val updatedEntities = current.entities.map { if (it.id == targetEnt.id) updatedEnt else it }
                                    commitModelChange(current.copy(entities = updatedEntities))
                                    selectedId = updatedEnt.id
                                    selectedControlIdx = newIdx
                                    pendingAddPointDist = null
                                    pendingAddPointEndpoint = null
                                    snappedPoint = computedPt
                                    statusText = String.format(Locale.US, "已按 %.2f %s 距离在线上增加点 #%d", pendingDist, currentUnit.label, newIdx + 1)
                                    return
                                }
                            }
                        }

                        val targetPoly = current.entities.firstOrNull {
                            it.id == selectedId && it is DxfEntity.PolylineEntity
                        } as? DxfEntity.PolylineEntity
                        if (targetPoly != null) {
                            val inserted = insertPointAlongEntityAtTap(targetPoly, tapWorld, nextEntityId)
                            if (inserted != null) {
                                val (updatedPoly, newIdx) = inserted
                                selectedControlIdx = newIdx
                                val updatedEntities = current.entities.map { if (it.id == targetPoly.id) updatedPoly else it }
                                commitModelChange(current.copy(entities = updatedEntities))
                                statusText = "已在点选线条上增加点 #${newIdx + 1}"
                                return
                            }
                        }

                        val hitSeg = findNearestSegment(tapWorld, current.entities, hitToleranceWorld * 1.8f)
                        if (hitSeg != null) {
                            val hitEnt = current.entities.firstOrNull { it.id == hitSeg.entityId }
                            if (hitEnt != null) {
                                val inserted = insertPointAlongEntityAtTap(hitEnt, tapWorld, nextEntityId)
                                if (inserted != null) {
                                    val (updatedEnt, newIdx) = inserted
                                    val updatedEntities = current.entities.map { if (it.id == hitEnt.id) updatedEnt else it }
                                    commitModelChange(current.copy(entities = updatedEntities))
                                    selectedId = updatedEnt.id
                                    selectedControlIdx = newIdx
                                    statusText = "已在点选线条上增加点 #${newIdx + 1}"
                                }
                            }
                        } else {
                            statusText = "请单击线条直接加点，或双击输入尺寸"
                        }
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
                        statusText = "已删除点选控制点（剩余 ${updatedPoly.controlPoints.size} 点）"
                    }

                    fun applyTargetControlPointCount(targetCount: Int) {
                        val current = model ?: return
                        val targetPoly = current.entities.firstOrNull {
                            it.id == selectedId && it is DxfEntity.PolylineEntity
                        } as? DxfEntity.PolylineEntity ?: return
                        val clamped = targetCount.coerceIn(2, 64)
                        val simplified = simplifyControlPointsPreservingShape(targetPoly, clamped)
                        val updatedEntities = current.entities.map { if (it.id == targetPoly.id) simplified else it }
                        commitModelChange(current.copy(entities = updatedEntities))
                        selectedControlIdx = 0
                        selectedPointIndices = emptySet()
                        statusText = "已设控制点数量为 ${simplified.controlPoints.size} 个"
                    }

                    fun moveSelectedPointsByDelta(dx: Float, dy: Float) {
                        val current = model ?: return
                        val targetPoly = current.entities.firstOrNull {
                            it.id == selectedId && it is DxfEntity.PolylineEntity
                        } as? DxfEntity.PolylineEntity ?: return
                        val baseCtrl = if (targetPoly.controlPoints.isNotEmpty()) {
                            targetPoly.controlPoints.toMutableList()
                        } else {
                            targetPoly.points.toMutableList()
                        }
                        if (baseCtrl.isEmpty()) return

                        val indicesToMove: Set<Int> = when {
                            selectedPointIndices.isNotEmpty() -> selectedPointIndices
                            selectedControlIdx != null && selectedControlIdx in baseCtrl.indices -> setOf(selectedControlIdx!!)
                            else -> setOf(0)
                        }

                        val baseFlags = MutableList(baseCtrl.size) { i ->
                            targetPoly.arcControlFlags.getOrElse(i) { false }
                        }
                        indicesToMove.forEach { idx ->
                            if (idx in baseCtrl.indices) {
                                val oldP = baseCtrl[idx]
                                baseCtrl[idx] = Pt2D(oldP.x + dx, oldP.y + dy)
                            }
                        }

                        val rebuilt = rebuildEditedPolyline(targetPoly, baseCtrl, baseFlags)
                        val updatedEntities = current.entities.map { if (it.id == targetPoly.id) rebuilt else it }
                        commitModelChange(current.copy(entities = updatedEntities))
                        statusText = String.format(
                            Locale.US,
                            "已移动 %d 个点 (ΔX=%.2f, ΔY=%.2f %s)",
                            indicesToMove.size,
                            dx,
                            dy,
                            currentUnit.label
                        )
                    }

                    fun moveSelectedEntityByDelta(dx: Float, dy: Float) {
                        val current = model ?: return
                        if (selectedId < 0) return
                        val updatedEntities = current.entities.map { ent ->
                            if (ent.id == selectedId) {
                                transformEntity(
                                    ent = ent,
                                    dx = dx,
                                    dy = dy,
                                    pivot = Pt2D(0f, 0f),
                                    angleDeg = 0f
                                )
                            } else {
                                ent
                            }
                        }
                        commitModelChange(current.copy(entities = updatedEntities))
                        statusText = String.format(
                            Locale.US,
                            "已移线 (ΔX=%.2f, ΔY=%.2f %s)",
                            dx,
                            dy,
                            currentUnit.label
                        )
                    }

                    fun moveGroupByDelta(dx: Float, dy: Float, recordUndo: Boolean = true) {
                        val current = model ?: return
                        val groupIds = if (lockedPieceGroupIds.isNotEmpty()) {
                            lockedPieceGroupIds
                        } else if (selectedId >= 0) {
                            setOf(selectedId)
                        } else {
                            emptySet()
                        }
                        if (groupIds.isEmpty()) return

                        val shadowed = ensureShadowSnapshotForGroup(current, groupIds)
                        val updatedEntities = shadowed.entities.map { ent ->
                            if (ent.id in groupIds) {
                                transformEntity(
                                    ent = ent,
                                    dx = dx,
                                    dy = dy,
                                    pivot = Pt2D(0f, 0f),
                                    angleDeg = 0f
                                )
                            } else {
                                ent
                            }
                        }
                        val b = computeBounds(updatedEntities)
                        val nextModel = shadowed.copy(
                            entities = updatedEntities,
                            minX = b[0],
                            minY = b[1],
                            maxX = b[2],
                            maxY = b[3]
                        )
                        if (recordUndo) {
                            commitModelChange(nextModel)
                        } else {
                            model = nextModel
                        }
                        transformPivot = transformPivot?.let { Pt2D(it.x + dx, it.y + dy) }
                            ?: computeGroupAnchor(updatedEntities, groupIds)
                        statusText = String.format(
                            Locale.US,
                            "已平移裁片 (ΔX=%.2f, ΔY=%.2f %s)",
                            dx,
                            dy,
                            currentUnit.label
                        )
                    }

                    fun rotateGroupByAngle(angleDeg: Float, recordUndo: Boolean = true) {
                        val current = model ?: return
                        val groupIds = if (lockedPieceGroupIds.isNotEmpty()) {
                            lockedPieceGroupIds
                        } else if (selectedId >= 0) {
                            setOf(selectedId)
                        } else {
                            emptySet()
                        }
                        if (groupIds.isEmpty()) return

                        val shadowed = ensureShadowSnapshotForGroup(current, groupIds)
                        val pivot = transformPivot ?: computeGroupAnchor(shadowed.entities, groupIds)
                        val updatedEntities = shadowed.entities.map { ent ->
                            if (ent.id in groupIds) {
                                transformEntity(
                                    ent = ent,
                                    dx = 0f,
                                    dy = 0f,
                                    pivot = pivot,
                                    angleDeg = angleDeg
                                )
                            } else {
                                ent
                            }
                        }
                        val b = computeBounds(updatedEntities)
                        val nextModel = shadowed.copy(
                            entities = updatedEntities,
                            minX = b[0],
                            minY = b[1],
                            maxX = b[2],
                            maxY = b[3]
                        )
                        if (recordUndo) {
                            commitModelChange(nextModel)
                        } else {
                            model = nextModel
                        }
                        statusText = String.format(Locale.US, "已旋转 %.1f°", angleDeg)
                    }

                    fun flipGroupAxis(flipHorizontalX: Boolean) {
                        val current = model ?: return
                        val groupIds = if (lockedPieceGroupIds.isNotEmpty()) {
                            lockedPieceGroupIds
                        } else if (selectedId >= 0) {
                            setOf(selectedId)
                        } else {
                            emptySet()
                        }
                        if (groupIds.isEmpty()) return

                        val shadowed = ensureShadowSnapshotForGroup(current, groupIds)
                        val pivot = transformPivot ?: computeGroupAnchor(shadowed.entities, groupIds)
                        val updatedEntities = shadowed.entities.map { ent ->
                            if (ent.id in groupIds) {
                                flipEntity(ent = ent, pivot = pivot, flipHorizontalX = flipHorizontalX)
                            } else {
                                ent
                            }
                        }
                        val b = computeBounds(updatedEntities)
                        val nextModel = shadowed.copy(
                            entities = updatedEntities,
                            minX = b[0],
                            minY = b[1],
                            maxX = b[2],
                            maxY = b[3]
                        )
                        commitModelChange(nextModel)
                        statusText = if (flipHorizontalX) "已左右翻转" else "已上下翻转"
                    }

                    /**
                     * 对称片补全：把选中的半片裁片沿竖直对称轴镜像复制出另一半，成为完整的对称裁片。
                     * 对称轴取该裁片布纹线的 x（若有），否则取外轮廓包围盒右边界。
                     * 镜像复制整组（各尺码），分配新 id 并重建归属，原半片保留。
                     */
                    // 解析某裁片锚点的对称线(M线)：先用整组实体几何检测，失败再退回原纸版布纹线/边界
                    fun resolveMirrorAxis(
                        anchor: DxfEntity.PolylineEntity,
                        groupEnts: List<DxfEntity>
                    ): MirrorAxis {
                        // 先用整组；未果则用同 baseName 全集（含被判 internal 的 M 线）
                        detectMirrorAxisFromGroup(anchor, groupEnts)?.let { return it }
                        val safeModel = model
                        if (safeModel != null) {
                            val bn = safeModel.gradedIdMeta[anchor.id]?.baseName
                            if (bn != null) {
                                val pool = safeModel.entities.filter { safeModel.gradedIdMeta[it.id]?.baseName == bn }
                                detectMirrorAxisFromGroup(anchor, pool)?.let { return it }
                            }
                        }
                        // 兜底：没有几何对称线时，用布纹线/包围盒中心，默认左右镜像
                        val bb = entityBounds(anchor)
                        var axisX = (bb[0] + bb[2]) * 0.5f
                        pieceGrainLines[anchor.id]?.let { axisX = (it.first.x + it.second.x) * 0.5f }
                        return MirrorAxis(Pt2D(axisX, 0f), true)
                    }

                    fun mirrorCompleteSelectedPiece() {
                        val current = model ?: return
                        // 判定哪些裁片需要对称：以原纸版的对称线(M线)为客观依据。
                        // 手动选中优先；未选中时自动对所有带 M 线的半片（前后片垂直M线、领子水平M线）补全，袖子无M线不补。
                        var outerIds: Set<Int> = selectedOuterPieceIds.filter { oid ->
                            current.entities.any { it.id == oid }
                        }.toSet()
                        var autoDetected = false
                        if (outerIds.isEmpty()) {
                            // 按 baseName 收集同一裁片的所有实体（含被判为 internal 的 M 线），逐个锚点检测对称线
                            val groupByBase = current.entities.groupBy { current.gradedIdMeta[it.id]?.baseName }
                            val withMirror = current.entities.filterIsInstance<DxfEntity.PolylineEntity>()
                                .filter { it.points.size >= 3 && isOuterSolidEntity(it) }
                                .filter { pe -> gradedVisibleIds == null || pe.id in gradedVisibleIds }
                                .filter { pe ->
                                    val bn = current.gradedIdMeta[pe.id]?.baseName
                                    val pool = if (bn != null) (groupByBase[bn].orEmpty()) else {
                                        val gids = collectPieceGroupIds(current.entities, pe)
                                        current.entities.filter { it.id in gids }
                                    }
                                    detectMirrorAxisFromGroup(pe, pool) != null
                                }
                                .map { it.id }
                            if (withMirror.isNotEmpty()) {
                                outerIds = withMirror.toSet()
                                autoDetected = true
                            }
                        }
                        if (outerIds.isEmpty()) {
                            statusText = "对称补全：未检测到带对称线的半片，请先用「选裁片」点选要补全的裁片"
                            return
                        }
                        val added = mutableListOf<DxfEntity>()
                        var createdPieces = 0
                        for (oid in outerIds) {
                            val anchor = current.entities.firstOrNull { it.id == oid }
                                as? DxfEntity.PolylineEntity ?: continue
                            // 该半片的所有尺码实体（整片一起镜像）
                            val groupIds = expandPieceIdsToLinkedGroup(
                                current,
                                collectPieceGroupIds(current.entities, anchor)
                            ).filter { id ->
                                // 只镜像这一裁片的实体（按 baseName 精确匹配），不碰其它裁片
                                current.gradedIdMeta[id]?.baseName.let { bn ->
                                    bn == null || bn == current.gradedIdMeta[oid]?.baseName
                                }
                            }.toSet()
                            val groupEnts = current.entities.filter { it.id in groupIds }
                            if (groupEnts.isEmpty()) continue

                            // 对称线与方向：垂直M线→绕 x 左右镜像；水平M线→绕 y 上下镜像
                            val axis = resolveMirrorAxis(anchor, groupEnts)
                            val mirrorPivot = axis.pivot
                            val flipX = axis.vertical

                            // 先为外轮廓分配新 id，作为镜像组的 owner
                            val idRemap = mutableMapOf<Int, Int>()
                            groupEnts.forEach { idRemap[it.id] = nextEntityId++ }
                            val newOuterId = idRemap[oid] ?: continue
                            for (ent in groupEnts) {
                                val mirrored = flipEntity(ent = ent, pivot = mirrorPivot, flipHorizontalX = flipX)
                                val newId = idRemap[ent.id]!!
                                val withNewId = when (mirrored) {
                                    is DxfEntity.LineEntity -> mirrored.copy(id = newId)
                                    is DxfEntity.PolylineEntity -> mirrored.copy(id = newId)
                                    is DxfEntity.CircleEntity -> mirrored.copy(id = newId)
                                    is DxfEntity.ArcEntity -> mirrored.copy(id = newId)
                                    is DxfEntity.TextEntity -> mirrored.copy(id = newId)
                                }
                                added.add(withOwnerPieceId(withNewId, newOuterId))
                            }
                            createdPieces++
                        }
                        if (added.isEmpty()) {
                            statusText = "对称补全失败：未找到可镜像的裁片实体"
                            return
                        }
                        // 追加镜像实体到模型；镜像片是独立新裁片，原半片保留、两者可分别移动
                        val mergedEntities = current.entities + added
                        val b = computeBounds(mergedEntities)
                        val nextModel = current.copy(
                            entities = mergedEntities,
                            minX = b[0], minY = b[1], maxX = b[2], maxY = b[3]
                        )
                        commitModelChange(nextModel)
                        allInitialEntities = mergedEntities.associateBy { it.id }
                        statusText = if (autoDetected)
                            "对称补全完成：按原纸版对称线自动补全 $createdPieces 个半片（前后片左右/领子上下，原片保留）"
                        else
                            "对称补全完成：已镜像生成 $createdPieces 个对称片（原半片保留，可分别移动）"
                    }

                    /** 结束对称片交互、清空临时状态 */
                    fun resetSymPick() {
                        symStage = 0
                        symPieceIds = emptySet()
                        symAxisStart = null
                        symAxisEnd = null
                        symAxisEntId = null
                    }

                    /**
                     * 对称片（新交互）：把已选样片沿用户点选的对称轴反射。
                     * 镜像实体与原片共用同一个 ownerPieceId，作为「一个」对称裁片整体（选中/移动联动），
                     * 满足“对称打开后是一个裁片不是两个”。原样片实体保留。
                     */
                    /**
                     * [对称片改版] 只画绿色虚线对称轴，不再镜像生成裁片。
                     * 用户诉求：对称轴左右为一整片，不做镜像，避免影响放码裁片。
                     * 因此这里仅沿用户点选的两点生成一条绿色虚线(LINE)，原样片一律不改动。
                     */
                    fun finishSymmetricPiece() {
                        val current = model
                        val a = symAxisStart
                        val b = symAxisEnd
                        if (current == null || a == null || b == null || symPieceIds.isEmpty()) {
                            statusText = "对称轴线失败：请选样片并点选对称轴"
                            resetSymPick()
                            return
                        }
                        if (hypot(b.x - a.x, b.y - a.y) < 1e-4f) {
                            statusText = "对称轴线失败：两点重合"
                            resetSymPick()
                            return
                        }
                        // 绿色虚线对称轴：用 colorArgb 固化绿色，绘制决策对 SYM_AXIS 层强制绿色+虚线。
                        val axisLine = DxfEntity.LineEntity(
                            id = nextEntityId++,
                            layer = "SYM_AXIS_DASH",
                            start = a,
                            end = b,
                            isInternal = true,
                            lineStyle = PolylineLineStyle.DASHED,
                            colorArgb = 0xFF22C55E.toInt(),
                            strokeWidthPx = activeLineThickness.pxWidth
                        )
                        val merged = current.entities + axisLine
                        val bb = computeBounds(merged)
                        commitModelChange(current.copy(entities = merged, minX = bb[0], minY = bb[1], maxX = bb[2], maxY = bb[3]))
                        allInitialEntities = merged.associateBy { it.id }
                        statusText = "已画绿色虚线对称轴（未生成镜像裁片）"
                        resetSymPick()
                    }

                    /** 对称片拾取：stage1 点选样片；stage2 点选一条线作为对称轴（取该线两端点）。
                     *  放在 resetSymPick / finishSymmetricPiece 之后，避免本地函数前向引用编译错误。 */
                    fun onSymPickTap(pt: Pt2D, hitToleranceWorld: Float) {
                        val current = model
                        if (current == null) { resetSymPick(); return }
                        when (symStage) {
                            1 -> {
                                val visibleEnts = if (gradedVisibleIds != null)
                                    current.entities.filter { it.id in gradedVisibleIds } else current.entities
                                val hit = findContainingPieceAtPoint(pt, visibleEnts, hitToleranceWorld)
                                if (hit == null) {
                                    statusText = "对称轴线：请点选样片内部"
                                    return
                                }
                                // 仅用于给出样片名提示；不再镜像生成裁片。
                                val baseGroup = collectPieceGroupIds(current.entities, hit)
                                symPieceIds = expandPieceIdsToLinkedGroup(current, baseGroup)
                                symStage = 2
                                statusText = "对称轴线：已选「${pieceInfoMap[hit.id]?.name ?: "裁片"}」，请点选对称轴两点"
                            }
                            2 -> {
                                // 点选一条线作为对称轴：优先点线工具(CUSTOM_LINE)画的线，其次任意线/折线段。
                                val visibleEnts = if (gradedVisibleIds != null)
                                    current.entities.filter { it.id in gradedVisibleIds } else current.entities
                                val tolWorld = hitToleranceWorld * 1.5f
                                val seg = findNearestSegmentAtPoint(pt, visibleEnts, tolWorld)
                                if (seg == null) {
                                    statusText = "对称片：请点选一条线（可用点线工具先画对称轴）"
                                    return
                                }
                                symAxisStart = seg.a
                                symAxisEnd = seg.b
                                symAxisEntId = if (seg.entId >= 0) seg.entId else null
                                finishSymmetricPiece()
                            }
                        }
                    }

                    fun resetSplitPick() {
                        splitStage = 0
                        splitCutEntId = null
                    }

                    /**
                     * 线分割拾取：stage1 点选要切开的裁片（自动选中），stage2 点选一条线作为切割线，
                     * 点线后弹出“是否保留原片”的确认框。放在 onSymPickTap 之后避免前向引用。
                     */
                    fun onSplitPickTap(pt: Pt2D, hitToleranceWorld: Float) {
                        val current = model
                        if (current == null) { resetSplitPick(); return }
                        val visibleEnts = if (gradedVisibleIds != null)
                            current.entities.filter { it.id in gradedVisibleIds } else current.entities
                        when (splitStage) {
                            1 -> {
                                val hit = findContainingPieceAtPoint(pt, visibleEnts, hitToleranceWorld * 1.2f)
                                if (hit == null) {
                                    statusText = "线分割：请点选要切开的裁片内部"
                                    return
                                }
                                // 点选即自动选中该裁片（组）
                                val grp = collectPieceGroupIds(current.entities, hit)
                                selectedOuterPieceIds = setOf(hit.id)
                                lockedPieceGroupIds = grp
                                selectedId = hit.id
                                splitStage = 2
                                statusText = "线分割：已选中裁片，请点选一条线作为切割线"
                            }
                            2 -> {
                                val seg = findNearestSegmentAtPoint(pt, visibleEnts, hitToleranceWorld * 1.5f)
                                if (seg == null || seg.entId < 0) {
                                    statusText = "线分割：请点选一条线（可用点线工具先画切割线）"
                                    return
                                }
                                splitCutEntId = seg.entId
                                showLineSplitDialog = true
                            }
                        }
                    }

                    /**
                     * 线分割：用点线工具画好的开放折线切开当前选中的裁片。
                     * - 切割线取最近一条 CUSTOM_LINE 图层、非闭合、≥2点的折线；
                     * - 被切裁片取当前选中的外轮廓（selectedOuterPieceIds，回退 selectedId）；
                     * - keepOriginal=false 时删除原裁片整组，=true 时保留原片；
                     * - 切割线本身在分割后删除（已完成使命）。
                     */
                    fun splitSelectedPieceByLine(keepOriginal: Boolean, preferCutId: Int? = null) {
                        val current = model ?: return
                        // 1) 切割线：优先用用户点选的那条线（preferCutId），否则回退到最新开放线。
                        val openLineIds: List<Pair<Int, List<Pt2D>>> = buildList {
                            current.entities.forEach { e ->
                                when (e) {
                                    is DxfEntity.PolylineEntity ->
                                        if (!e.closed && e.points.size >= 2) add(e.id to e.points)
                                    is DxfEntity.LineEntity ->
                                        add(e.id to listOf(e.start, e.end))
                                    else -> Unit
                                }
                            }
                        }
                        val cutPick: Pair<Int, List<Pt2D>>? = when {
                            preferCutId != null -> openLineIds.firstOrNull { it.first == preferCutId }
                            else -> current.entities.filterIsInstance<DxfEntity.PolylineEntity>()
                                .filter { it.layer.startsWith("CUSTOM_LINE") && !it.closed && it.points.size >= 2 }
                                .maxByOrNull { it.id }?.let { ce -> ce.id to ce.points }
                                ?: openLineIds.maxByOrNull { it.first }
                        }
                        if (cutPick == null) {
                            statusText = "线分割：请先画一条开放切割线，或用点线工具画一条穿过裁片的线"
                            return
                        }
                        val cutEntId = cutPick.first
                        val cutPoints = cutPick.second

                        // 2) 被切裁片外轮廓 id
                        val targetOuterIds = LinkedHashSet<Int>()
                        selectedOuterPieceIds.forEach { oid ->
                            val e = current.entities.firstOrNull { it.id == oid }
                            if (e is DxfEntity.PolylineEntity && e.points.size >= 3 && isPieceOuter(e, current.entities)) {
                                targetOuterIds.add(oid)
                            }
                        }
                        if (targetOuterIds.isEmpty()) {
                            val sel = current.entities.firstOrNull { it.id == selectedId }
                            if (sel is DxfEntity.PolylineEntity && sel.points.size >= 3 && isPieceOuter(sel, current.entities)) {
                                targetOuterIds.add(sel.id)
                            }
                        }
                        if (targetOuterIds.isEmpty()) {
                            statusText = "线分割：请先用「选裁片」点选要切开的一块裁片"
                            return
                        }

                        val added = mutableListOf<DxfEntity>()
                        val removeIds = mutableSetOf<Int>()
                        val demoted = mutableMapOf<Int, DxfEntity>() // 保留原片时需要降级的原片实体
                        val newOuterIds = mutableSetOf<Int>()
                        val newInfos = mutableMapOf<Int, PieceInfo>()
                        val defaultZipEntry = zipSession?.entries?.firstOrNull { it.parsedAsText }?.name
                        val strokeW = activeLineThickness.pxWidth
                        var splitCount = 0

                        for (oid in targetOuterIds) {
                            val outer = current.entities.firstOrNull { it.id == oid }
                                as? DxfEntity.PolylineEntity ?: continue
                            val result = splitPolygonByPolyline(outer.points, cutPoints)
                            if (result == null) continue
                            val baseInfo = pieceInfoMap[oid] ?: PieceInfo()
                            // [问题4] 原片各边缝份：分割后只有切割线产生的新边用默认缝份，
                            // 其余来自原轮廓的边原样继承，绝不把四周缝份重置成默认值。
                            val oldSeams = pieceEdgeSeamsMm[oid]
                            result.pieces.forEachIndexed { idx, pts ->
                                val pid = nextEntityId++
                                newOuterIds.add(pid)
                                val color = outer.colorArgb
                                val dxfIdx = outer.dxfColorIndex
                                // 新外轮廓（实线）——决定独立裁片身份
                                added.add(
                                    DxfEntity.PolylineEntity(
                                        id = pid,
                                        layer = "NEW_PIECE_SOLID",
                                        points = pts,
                                        closed = true,
                                        isInternal = false,
                                        colorArgb = color,
                                        dxfColorIndex = dxfIdx,
                                        controlPoints = pts,
                                        arcControlFlags = List(pts.size) { false },
                                        sourceZipEntry = defaultZipEntry,
                                        lineStyle = PolylineLineStyle.SOLID,
                                        strokeWidthPx = strokeW,
                                        ownerPieceId = pid
                                    )
                                )
                                // [线分割加缝] 切割边用默认缝份，原轮廓边继承原片缝份（无则保持 0，不改动）。
                                val inheritedSeams = inheritSeamsForSplitPiece(
                                    newPts = pts,
                                    cutEdge = result.cutEdge,
                                    oldPts = outer.points,
                                    oldSeamsMm = oldSeams,
                                    defaultSeamMm = seamAllowanceMm
                                )
                                pieceEdgeSeamsMm = pieceEdgeSeamsMm + (pid to inheritedSeams)
                                // [线分割加缝] 依据逐边继承宽度真正生成缝份虚线实体（PIECE_SEAM_DASH）：
                                // 切割边=默认缝份向外、其余边=原片对应边宽度。此前只写入 pieceEdgeSeamsMm
                                // 却不生成实体，导致分割后画布上看不到缝份线。
                                val cleanForSeam = seamCanonicalPoly(pts)
                                val seamOutMm = seamCutWidthsMm(inheritedSeams)
                                if (cleanForSeam.size >= 3 && seamOutMm.any { abs(it) > 0.01f }) {
                                    val offsetsUnit = List(cleanForSeam.size) { i ->
                                        seamOutMm.getOrElse(i) { 0f } / currentUnit.mmFactor
                                    }
                                    val seamPts = offsetClosedPolygonSigned(
                                        poly = cleanForSeam,
                                        signedOffsetsUnit = offsetsUnit,
                                        foldBackThresholdUnit = SEAM_FOLDBACK_MM / currentUnit.mmFactor,
                                        maxInwardUnit = inwardOffsetLimitUnit(cleanForSeam)
                                    )
                                    if (seamPts.size >= 3) {
                                        added.add(
                                            DxfEntity.PolylineEntity(
                                                id = nextEntityId++,
                                                layer = "PIECE_SEAM_DASH",
                                                points = seamPts,
                                                closed = true,
                                                isInternal = true,
                                                colorArgb = color,
                                                dxfColorIndex = dxfIdx,
                                                controlPoints = seamPts,
                                                arcControlFlags = List(seamPts.size) { false },
                                                sourceZipEntry = defaultZipEntry,
                                                lineStyle = PolylineLineStyle.DASHED,
                                                strokeWidthPx = strokeW,
                                                ownerPieceId = pid
                                            )
                                        )
                                    }
                                }
                                // [布纹线按原裁片] 继承原片布纹线方向/角度，而非强制水平。
                                // 原片有布纹线（可能由原纸版图层识别）→取其真实角度固化为新片手动模式(3)，
                                // 保证新片与原片布纹方向一致；否则退回原片 pieceInfo 的 grainMode/grainAngleDeg。
                                val origGrain = pieceGrainLines[oid]
                                val newGrainMode: Int
                                val newGrainAngle: Float
                                if (origGrain != null) {
                                    val gdx = origGrain.second.x - origGrain.first.x
                                    val gdy = origGrain.second.y - origGrain.first.y
                                    newGrainAngle = Math.toDegrees(atan2(gdy.toDouble(), gdx.toDouble())).toFloat()
                                    newGrainMode = 3
                                } else {
                                    newGrainMode = baseInfo.grainMode
                                    newGrainAngle = baseInfo.grainAngleDeg
                                }
                                val bb = computeBounds(
                                    listOf(DxfEntity.PolylineEntity(id = 0, layer = "", points = pts, closed = true))
                                )
                                val cx = (bb[0] + bb[2]) * 0.5f
                                val cy = (bb[1] + bb[3]) * 0.5f
                                val grainHalf = min(bb[2] - bb[0], bb[3] - bb[1]) * 0.15f
                                val grad = newGrainAngle * (PI / 180.0).toFloat()
                                val gdx = cos(grad) * grainHalf
                                val gdy = sin(grad) * grainHalf
                                if (grainHalf > 1e-4f) {
                                    added.add(
                                        DxfEntity.LineEntity(
                                            id = nextEntityId++,
                                            layer = "GRAINLINE_ARROW",
                                            start = Pt2D(cx - gdx, cy - gdy),
                                            end = Pt2D(cx + gdx, cy + gdy),
                                            isInternal = true,
                                            colorArgb = DrawColorPreset.ORANGE.color.toArgb(),
                                            dxfColorIndex = DrawColorPreset.ORANGE.dxfColorIndex,
                                            sourceZipEntry = defaultZipEntry,
                                            lineStyle = PolylineLineStyle.ARROW,
                                            strokeWidthPx = strokeW,
                                            ownerPieceId = pid
                                        )
                                    )
                                }
                                newInfos[pid] = baseInfo.copy(
                                    name = "${baseInfo.name.ifEmpty { "裁片" }}-${idx + 1}",
                                    qty = 1,
                                    grainMode = newGrainMode,
                                    grainAngleDeg = newGrainAngle
                                )
                            }
                            val originalGroupIds = collectPieceGroupIds(current.entities, outer)
                            if (!keepOriginal) {
                                removeIds.addAll(originalGroupIds)
                            } else {
                                // 保留原片：把原片外轮廓降级为“非激活”虚线内部线，
                                // 否则它与新片重叠、仍被判为 pieceOuter，导致新片被当成内部洞线而看不到。
                                for (gid in originalGroupIds) {
                                    val e = current.entities.firstOrNull { it.id == gid }
                                    if (e is DxfEntity.PolylineEntity && e.id == oid) {
                                        demoted[gid] = e.copy(
                                            isInternal = true,
                                            lineStyle = PolylineLineStyle.DASHED,
                                            layer = "OLD_PIECE_INACTIVE",
                                            ownerPieceId = oid
                                        )
                                    } else if (e != null) {
                                        demoted[gid] = withOwnerPieceId(e, oid)
                                    }
                                }
                            }
                            splitCount++
                        }

                        if (splitCount == 0 || newOuterIds.isEmpty()) {
                            statusText = "线分割失败：切割线未与选中裁片有效相交（需从裁片一侧穿入、另一侧穿出）"
                            return
                        }

                        // 切割线完成使命后删除
                        removeIds.add(cutEntId)
                        val merged = current.entities
                            .filterNot { it.id in removeIds }
                            .map { demoted[it.id] ?: it } + added
                        val b = computeBounds(merged)
                        val nextModel = current.copy(
                            entities = merged,
                            minX = b[0], minY = b[1], maxX = b[2], maxY = b[3]
                        )
                        commitModelChange(nextModel)
                        allInitialEntities = merged.associateBy { it.id }
                        pieceInfoMap = pieceInfoMap + newInfos
                        activePieceSubMode = PieceToolSubMode.SELECT_PIECE
                        rebuildPieceSelectionFromOuterIds(nextModel, newOuterIds)
                        statusText = if (keepOriginal)
                            "线分割完成：新增 ${newOuterIds.size} 个裁片，原裁片保留"
                        else
                            "线分割完成：原裁片已拆成 ${newOuterIds.size} 个新裁片"
                    }

                    fun performUndo() {
                        val current = model ?: return
                        if (undoStack.isEmpty()) return
                        val prev = undoStack.last()
                        undoStack = undoStack.dropLast(1)
                        redoStack = redoStack + current
                        model = prev
                        selectedControlIdx = null
                        selectedPointIndices = emptySet()
                        statusText = "已撤销"
                    }

                    fun performRedo() {
                        val current = model ?: return
                        if (redoStack.isEmpty()) return
                        val next = redoStack.last()
                        redoStack = redoStack.dropLast(1)
                        undoStack = undoStack + current
                        model = next
                        selectedControlIdx = null
                        selectedPointIndices = emptySet()
                        statusText = "已恢复"
                    }

                    fun openFileWithUnit(uri: Uri, chosenUnit: LengthUnit, convertSeams: Boolean, importFull: Boolean, forcePdf: Boolean = false) {
                        try {
                            val baseName = resolveDisplayName(this@MainActivity, uri)
                            // 优先复用 prepareOpenUri 已读入的字节，避免对同一文件二次 readAllBytes。
                            val bytes = pendingBytes ?: contentResolver.openInputStream(uri)?.use { DxfParser.readAllBytes(it) }
                            if (bytes == null || bytes.isEmpty()) {
                                statusText = "无法读取文件内容"
                                return
                            }
                            // 字节已交给本次打开流程，及时释放引用，避免大文件常驻内存。
                            pendingBytes = null

                            // [需求4] 打开 PDF：从内容流提取矢量路径，作为可编辑折线导入，
                            // 后续单位换算/裁片信息初始化与 DXF 完全一致（物理尺寸按所选单位解释）。
                            // PDF 解析放到后台线程执行，避免大内容流卡住主线程触发 ANR（截图场景）。
                            if (forcePdf || PdfVectorParser.isPdf(bytes)) {
                                statusText = "正在解析 PDF，请稍候…"
                                Thread {
                                    // 捕获 Throwable（含 OutOfMemoryError / StackOverflowError）：
                                    // 只 catch Exception 时，解析异常OOM会让线程静默崩溃、Handler 不回填，
                                    // 界面就永远停在“正在解析 PDF，请稍候…”（截图现象）。
                                    val parsedModel: DxfModel? = try {
                                        val pdfModel = PdfVectorParser.parse(bytes, startId = 100000)
                                        // PDF 内容流坐标单位固定为 pt（1/72 英寸），与单位对话框选择无关。
                                        // 旧版把 pt 当 chosenUnit(mm) 处理，导致尺寸放大 1/0.3528≈2.83 倍
                                        // （实测同一裁片 43.47cm 应为 15.34cm）。这里固定 pt→cm：25.4/72/10。
                                        val ptToCm = 25.4f / 72f / 10f
                                        // [需求1] PDF 按 DXF 逻辑定线型：外框虚线/内框实线、矩形框线剔除、内外连成整体。
                                        applyPdfDxfRoles(normalizeImportedTexts(scaleModel(pdfModel, ptToCm)))
                                    } catch (t: Throwable) {
                                        null
                                    }
                                    // 所有 Compose 状态更新必须回到主线程
                                    Handler(Looper.getMainLooper()).post {
                                        if (parsedModel == null) {
                                            statusText = "PDF 解析失败（文件可能损坏或内容异常）"
                                            return@post
                                        }
                                        val unitModel = parsedModel
                                        if (pendingIsInsert) {
                                            val cur = model
                                            if (cur == null) {
                                                statusText = "插入失败：请先打开一个文件"
                                                pendingIsInsert = false
                                                return@post
                                            }
                                            val (inserted, newNextId) = reIdAndAppend(cur, unitModel, nextEntityId)
                                            model = inserted
                                            allInitialEntities = inserted.entities.associateBy { it.id }
                                            nextEntityId = newNextId
                                            pendingIsInsert = false
                                            pendingIsPdf = false
                                            undoStack = emptyList(); redoStack = emptyList()
                                            selectedId = -1
                                            selectedOuterPieceIds = emptySet()
                                            lockedPieceGroupIds = emptySet()
                                            fitCounter++
                                            // [PDF插入裁片名] 插入路径此前漏调 extractPdfPieceInfo，
                                            // 导致插入的 PDF 裁片名/尺码/数量不带入（截图现象）。
                                            // 基于插入后的完整 model 提取（净样为 PDF_NET_SOLID，可被识别），
                                            // 用 + 合并：新插入的裁片信息覆盖同 id，原有文件信息保留。
                                            pieceInfoMap = pieceInfoMap + extractPdfPieceInfo(inserted)
                                            statusText = "已插入 ${unitModel.entities.size} 条 PDF 矢量线到当前文件"
                                            return@post
                                        }
                                        currentBaseFileName = baseName
                                        currentUnit = LengthUnit.CM
                                        zipSession = null
                                        model = unitModel
                                        allInitialEntities = unitModel.entities.associateBy { it.id }
                                        nextEntityId = (unitModel.entities.maxOfOrNull { it.id } ?: 100000) + 1
                                        undoStack = emptyList()
                                        redoStack = emptyList()
                                        selectedId = -1
                                        selectedOuterPieceIds = emptySet()
                                        lockedPieceGroupIds = emptySet()
                                        transformPivot = null
                                        selectedControlIdx = null
                                        selectedPointIndices = emptySet()
                                        alignPickMode = false; alignPts = emptyList()
                                        pointToPointPts = emptyList()
                                        measureStart = null; measureEnd = null
                                        measuredSegments = emptyList(); measuredAreas = emptyList()
                                        dividedMarkers = emptyList()
                                        divideTwoPtStart = null; pendingDivideTwoPtEnd = null
                                        drawPoints = emptyList(); snappedPoint = null
                                        fitCounter++
                                        seamSwapUndo.clear()
                                        seamSwapEdgeUndo.clear()
                                        // [PDF裁片名恢复] 从 PDF 文字实体恢复每个净样裁片的名称/尺码/面料/数量。
                                        // 只对少量净样圈×文字做就近匹配，避免对成千上万折线跑 O(n²) 卡主线程。
                                        gradedBaseSize = null
                                        pieceInfoMap = extractPdfPieceInfo(unitModel)
                                        importedBaseOnly = false
                                        statusText = if (unitModel.entities.isEmpty()) {
                                            "PDF 未提取到矢量线条（可能是扫描件/纯文字 PDF，或页面被栅格化）"
                                        } else {
                                            "已导入 PDF：${unitModel.entities.size} 条矢量线 (cm)"
                                        }
                                    }
                                }.start()
                                return
                            }

                            // Gerber ZIP 仅用于 GERBER，当前暂不支持打开：直接拦截，绝不对 DXF 走 ZIP 解析。
                            // （DXF 打开路径不读取/不尝试任何 ZIP 逻辑，保证速度。）
                            if (isZipBytesOrUri(this@MainActivity, uri, bytes)) {
                                zipSession = null
                                statusText = "Gerber ZIP 打开暂不可用，请提供 ASCII DXF 文件"
                                return
                            }

                            // [大文件ANR修复] DXF 解析搬到后台线程：对照 PDF 分支已有的
                            // Thread + Handler 模式。030299 约 4.8 万实体，parseBytes 内的
                            // assignPieceOwnershipOnLoad 是 O(实体×外轮廓) 的逐实体归属计算，
                            // 在主线程跑会触发系统"应用无响应"对话框（截图场景）。
                            // 原"解析 + 初始化"逻辑整体抽成局部函数，解析结果回主线程后调用；
                            // 函数体内的 return 语义保持不变（只返回该局部函数）。
                            statusText = "正在解析 DXF，请稍候…"
                            fun applyParsedDxf(unitModel: DxfModel, nextIdAfterDxf: Int) {
                            // [插入] 把新文件实体追加到当前 model：重新编号避免 id 冲突，
                            // 并保留当前文件状态（不重置 undo/selection/单位）。
                            if (pendingIsInsert) {
                                val cur = model
                                if (cur == null) {
                                    statusText = "插入失败：请先打开一个文件"
                                    pendingIsInsert = false
                                    return
                                }
                                // 插入也遵循导入范围选择：选了基码则先把待插入的全码文件裁到基准码一套，
                                // 避免插入后所有尺码平铺、不合并成一个整体。
                                val insertModel = if (!importFull) trimModelToBaseSize(unitModel) else unitModel
                                // [DXF插入裁片信息] 插入与打开一致：都要把裁片名/尺码/面料/数量带入。
                                // reIdAndAppend 已把待插入文件的 gradedGroups / pieceQtyByName / pieceFabricByName
                                // 按新 id 并入 inserted；这里记住插入前的 id 下限、旧 pieceInfoMap 与基准码，
                                // 插入后重新提取，只取新 id(>= nextIdBeforeInsert) 的信息并 + 合并回，
                                // 保证新插入裁片信息生效、原有（可能已编辑）裁片信息不被覆盖。
                                val nextIdBeforeInsert = nextEntityId
                                val infoBeforeInsert = pieceInfoMap
                                val baseSizeBeforeInsert = gradedBaseSize
                                val (inserted, newNextId) = reIdAndAppend(cur, insertModel, nextEntityId)
                                model = inserted
                                allInitialEntities = inserted.entities.associateBy { it.id }
                                nextEntityId = newNextId
                                pendingIsInsert = false
                                pendingIsPdf = false
                                undoStack = emptyList(); redoStack = emptyList()
                                selectedId = -1
                                selectedOuterPieceIds = emptySet()
                                lockedPieceGroupIds = emptySet()
                                fitCounter++
                                initGradedAndPieceInfo(inserted)
                                pieceInfoMap = infoBeforeInsert + pieceInfoMap.filterKeys { it >= nextIdBeforeInsert }
                                gradedBaseSize = baseSizeBeforeInsert
                                statusText = "已插入 ${insertModel.entities.size} 个图元到当前文件" +
                                    (if (!importFull && insertModel.entities.size != unitModel.entities.size) "（仅基准码）" else "") +
                                    "（含裁片信息）"
                                return
                            }
                            currentBaseFileName = baseName
                            currentUnit = LengthUnit.CM
                            zipSession = null
                            model = unitModel
                            allInitialEntities = unitModel.entities.associateBy { it.id }
                            nextEntityId = max(nextIdAfterDxf, (unitModel.entities.maxOfOrNull { it.id } ?: 100000) + 1)
                            undoStack = emptyList()
                            redoStack = emptyList()
                            selectedId = -1
                            selectedOuterPieceIds = emptySet()
                            lockedPieceGroupIds = emptySet()
                            transformPivot = null
                            selectedControlIdx = null
                            selectedPointIndices = emptySet()
                            alignPickMode = false
                            alignPts = emptyList()
                            pointToPointPts = emptyList()
                            measureStart = null
                            measureEnd = null
                            measuredSegments = emptyList()
                            measuredAreas = emptyList()
                            dividedMarkers = emptyList()
                            divideTwoPtStart = null
                            pendingDivideTwoPtEnd = null
                            drawPoints = emptyList()
                            snappedPoint = null
                            fitCounter++
                            // 缝份转换改在导入窗口内选择：导入即按选择执行，不再单独弹窗。
                            seamSwapUndo.clear()
                            seamSwapEdgeUndo.clear()
                            // [速度优化] 基码模式先裁剪到基准码一套（数千→数百实体），再跑逐实体 O(n²) 初始化，
                            // 避免打开基码也要几十秒（原来是在全码上跑完 promote/init 才裁剪）。
                            if (!importFull) {
                                model?.let { full ->
                                    val trimmed = trimModelToBaseSize(full)
                                    if (trimmed.entities.size != full.entities.size) {
                                        model = trimmed
                                        allInitialEntities = trimmed.entities.associateBy { it.id }
                                        importedBaseOnly = true
                                    }
                                }
                            } else {
                                importedBaseOnly = false
                            }
                            // 全码文件：先把虚线轮廓升级为实线裁片，再初始化裁片信息/基码
                            promoteGradedPieceOutlines()
                            initGradedAndPieceInfo(model ?: unitModel)
                            if (convertSeams) convertImportedSeamsRoles()
                            statusText = "已加载 ${model?.entities?.size ?: unitModel.entities.size} 个图元 (${chosenUnit.label})" +
                                (if (importedBaseOnly) "（仅基准码 ${model?.detectedBaseSize ?: ""}，手机流畅模式）" else "（全码）")
                            } // end applyParsedDxf

                            // 后台线程执行 parseBytes（重计算），完成后把结果交回主线程更新 UI。
                            Thread {
                                val pair: Pair<DxfModel, Int>? = try {
                                    val p = DxfParser.parseBytes(bytes, startId = 100000)
                                    if (p.first.isBinaryDxf) {
                                        null
                                    } else {
                                        // 导入按所选文件单位解析，打开后统一以 cm 显示（物理尺寸不变）
                                        val ratio = chosenUnit.mmFactor / LengthUnit.CM.mmFactor
                                        normalizeImportedTexts(scaleModel(p.first, ratio)) to p.second
                                    }
                                } catch (t: Throwable) { null }
                                Handler(Looper.getMainLooper()).post {
                                    if (pair == null) {
                                        zipSession = null
                                        statusText = "DXF 解析失败：文件可能过大、损坏或为二进制 DXF"
                                        return@post
                                    }
                                    try {
                                        applyParsedDxf(pair.first, pair.second)
                                    } catch (e: Exception) {
                                        statusText = "打开失败: ${e.message ?: "未知错误"}"
                                    }
                                }
                            }.start()
                        } catch (e: Exception) {
                            statusText = "打开失败: ${e.message ?: "未知错误"}"
                        }
                    }

                    fun prepareOpenUri(uri: Uri, isInsert: Boolean = false) {
                        pendingIsInsert = isInsert
                        try {
                            val bytes = contentResolver.openInputStream(uri)?.use { DxfParser.readAllBytes(it) }
                            if (bytes == null || bytes.isEmpty()) {
                                statusText = "无法读取文件内容"
                                return
                            }
                            // Gerber ZIP 仅用于 GERBER，当前暂不支持打开：直接提示并返回，不缓存、不弹单位框。
                            if (isZipBytesOrUri(this@MainActivity, uri, bytes)) {
                                statusText = "Gerber ZIP 打开暂不可用，请提供 ASCII DXF 文件"
                                return
                            }
                            // 读到的字节缓存起来，确定单位后 openFileWithUnit 直接复用，避免二次读取。
                            pendingBytes = bytes
                            // 导入一律默认按 MM 解析纸样文件；检测到的文件头单位仅作提示，不改变默认。
                            // 打开后界面显示单位由 openFileWithUnit 统一切到 CM。
                            if (PdfVectorParser.isPdf(bytes)) {
                                pendingUri = uri
                                pendingOpenUnit = LengthUnit.MM
                                pendingIsPdf = true
                                detectedUnitNote = "PDF 矢量文件不含可靠单位信息，请按图纸实际单位选择，避免尺寸偏差"
                                showUnitPickerDialog = true
                                return
                            }
                            val (detected, note) = DxfParser.detectInsUnitsFromBytes(bytes)
                            pendingUri = uri
                            pendingOpenUnit = LengthUnit.MM
                            pendingIsPdf = false
                            detectedUnitNote = if (detected != null) "$note（导入仍默认按 mm）" else note
                            showUnitPickerDialog = true
                        } catch (e: Exception) {
                            statusText = "读取文件头失败: ${e.message ?: "未知错误"}"
                        }
                    }

                    val openDxfLauncher = rememberLauncherForActivityResult(
                        contract = ActivityResultContracts.OpenDocument()
                    ) { uri: Uri? ->
                        if (uri != null) {
                            prepareOpenUri(uri, isInsert = false)
                        }
                    }
                    // 插入：选文件后走同一套单位对话框/解析流程，最后把实体追加到当前文件。
                    val insertDxfLauncher = rememberLauncherForActivityResult(
                        contract = ActivityResultContracts.OpenDocument()
                    ) { uri: Uri? ->
                        if (uri != null) {
                            prepareOpenUri(uri, isInsert = true)
                        }
                    }

                    val exportDxfLauncher = rememberLauncherForActivityResult(
                        contract = ActivityResultContracts.CreateDocument("application/dxf")
                    ) { uri: Uri? ->
                        val current = model
                        if (uri != null && current != null) {
                            try {
                                contentResolver.openOutputStream(uri)?.use { os ->
                                    DxfParser.exportDxf(current, currentUnit, os, pieceInfoMap)
                                }
                                statusText = "已另存 DXF (${current.entities.size} 个图元，含裁片信息)"
                            } catch (e: Exception) {
                                statusText = "导出 DXF 失败: ${e.message ?: "未知错误"}"
                            }
                        }
                    }

                    val exportPdfLauncher = rememberLauncherForActivityResult(
                        contract = ActivityResultContracts.CreateDocument("application/pdf")
                    ) { uri: Uri? ->
                        val current = model
                        if (uri != null && current != null) {
                            try {
                                contentResolver.openOutputStream(uri)?.use { os ->
                                    DxfParser.exportScaleOnePdf(
                                        model = current,
                                        unit = currentUnit,
                                        out = os,
                                        includePieceFill = showPieceColorFill,
                                        fillAlpha = pieceFillAlpha,
                                        pieceFillColorMap = pieceFillColorMap,
                                        visibleIds = gradedVisibleIds,
                                        pieceInfoMap = pieceInfoMap
                                    )
                                }
                                statusText = "已另存 1:1 比例 PDF (${currentUnit.label})"
                            } catch (e: Exception) {
                                statusText = "导出 PDF 失败: ${e.message ?: "未知错误"}"
                            }
                        }
                    }

                    val exportZipLauncher = rememberLauncherForActivityResult(
                        contract = ActivityResultContracts.CreateDocument("application/zip")
                    ) { uri: Uri? ->
                        val current = model
                        if (uri != null && current != null) {
                            try {
                                contentResolver.openOutputStream(uri)?.use { os ->
                                    DxfParser.exportGerberZip(zipSession, current, os)
                                }
                                statusText = "已另存 Gerber ZIP (${current.entities.size} 个图元)"
                            } catch (e: Exception) {
                                statusText = "导出 ZIP 失败: ${e.message ?: "未知错误"}"
                            }
                        }
                    }

                    LaunchedEffect(incomingUri) {
                        if (incomingUri != null && model == null) {
                            prepareOpenUri(incomingUri)
                        }
                    }

                    if (showUnitPickerDialog && pendingUri != null) {
                        AppDialog(
                            onDismissRequest = {
                                showUnitPickerDialog = false
                                pendingUri = null
                                pendingBytes = null
                            },
                            title = { Text(if (pendingIsPdf) "导入 PDF 矢量文件" else "选择打开单位") },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = if (pendingIsPdf) detectedUnitNote else "文件检测：$detectedUnitNote",
                                        fontSize = 13.sp,
                                        color = Color(0xFF334155)
                                    )
                                    Text(
                                        text = "导入单位（默认 mm，打开后界面按 cm 显示）：",
                                        fontSize = 13.sp,
                                        color = Color(0xFF94A3B8)
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        LengthUnit.entries.forEach { u ->
                                            val selected = pendingOpenUnit == u
                                            Button(
                                                onClick = { pendingOpenUnit = u },
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = if (selected) Color(0xFF2563EB) else Color(0xFF1F2937),
                                                    contentColor = if (selected) Color.White else Color(0xFFE5E7EB)
                                                )
                                            ) {
                                                Text(u.label)
                                            }
                                        }
                                    }
                                    // PDF 打开分支不使用 importFull，且 PDF 没有全码/基码概念，
                                    // 对 PDF 隐藏这一项，避免用户误以为选了会生效。
                                    if (!pendingIsPdf) {
                                        Text(
                                            text = "导入范围（全码在手机上较慢）：",
                                            fontSize = 13.sp,
                                            color = Color(0xFF94A3B8)
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            listOf(false to "基码(推荐)", true to "全码").forEach { (value, label) ->
                                                val selected = pendingImportFull == value
                                                Button(
                                                    onClick = { pendingImportFull = value },
                                                    colors = ButtonDefaults.buttonColors(
                                                        containerColor = if (selected) Color(0xFF2563EB) else Color(0xFF1F2937),
                                                        contentColor = if (selected) Color.White else Color(0xFFE5E7EB)
                                                    )
                                                ) {
                                                    Text(label)
                                                }
                                            }
                                        }
                                    }
                                }
                            },
                            confirmButton = {
                                TextButton(
                                    onClick = {
                                        val targetUri = pendingUri
                                        val chosen = pendingOpenUnit
                                        val full = pendingImportFull
                                        showUnitPickerDialog = false
                                        pendingUri = null
                                        if (targetUri != null) {
                                            // 导入弹窗已移除“缝份交换”选项：导入时不转换，保留原纸版轮廓/缝份属性
                                            // 传 forcePdf：确保按 prepareOpenUri 的检测结果走 PDF 分支，不因二次字节检测偏差误入 DXF。
                                            openFileWithUnit(targetUri, chosen, false, full, forcePdf = pendingIsPdf)
                                        }

                                    }
                                ) {
                                    Text("确定打开")
                                }
                            },
                            dismissButton = {
                                TextButton(
                                    onClick = {
                                        showUnitPickerDialog = false
                                        pendingUri = null
                                        pendingBytes = null
                                    }
                                ) {
                                    Text("取消")
                                }
                            }
                        )
                    }

                    if (showColorPaletteDialog) {
                        AppDialog(
                            onDismissRequest = { showColorPaletteDialog = false },
                            title = { Text("选择颜色与线粗") },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Text("颜色（选中图元将同步变色）：", fontSize = 13.sp, color = Color(0xFF334155))
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        DrawColorPreset.entries.take(5).forEach { preset ->
                                            val isSel = activeColorPreset == preset
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                modifier = Modifier.clickable {
                                                    applyLineColorToSelectedEntity(preset)
                                                    showColorPaletteDialog = false
                                                }
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(30.dp)
                                                        .clip(CircleShape)
                                                        .background(preset.color)
                                                        .border(
                                                            width = if (isSel) 3.dp else 1.dp,
                                                            color = if (isSel) Color(0xFFE5E7EB) else Color(0xFF94A3B8),
                                                            shape = CircleShape
                                                        )
                                                )
                                                Text(preset.label, fontSize = 11.sp)
                                            }
                                        }
                                    }
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        DrawColorPreset.entries.drop(5).forEach { preset ->
                                            val isSel = activeColorPreset == preset
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                modifier = Modifier.clickable {
                                                    applyLineColorToSelectedEntity(preset)
                                                    showColorPaletteDialog = false
                                                }
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(30.dp)
                                                        .clip(CircleShape)
                                                        .background(preset.color)
                                                        .border(
                                                            width = if (isSel) 3.dp else 1.dp,
                                                            color = if (isSel) Color(0xFFE5E7EB) else Color(0xFF94A3B8),
                                                            shape = CircleShape
                                                        )
                                                )
                                                Text(preset.label, fontSize = 11.sp)
                                            }
                                        }
                                    }

                                    Text("线条粗细：", fontSize = 13.sp, color = Color(0xFF334155))
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        LineThicknessPreset.entries.forEach { thick ->
                                            val isSel = activeLineThickness == thick
                                            Button(
                                                onClick = {
                                                    applyLineThicknessToSelectedOrActive(thick)
                                                    showColorPaletteDialog = false
                                                },
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = if (isSel) Color(0xFF2563EB) else Color(0xFF1F2937),
                                                    contentColor = if (isSel) Color.White else Color(0xFFE5E7EB)
                                                )
                                            ) {
                                                Text(thick.label, fontSize = 11.sp, maxLines = 1, softWrap = false)
                                            }
                                        }
                                    }
                                }
                            },
                            confirmButton = {
                                TextButton(onClick = { showColorPaletteDialog = false }) {
                                    Text("关闭")
                                }
                            }
                        )
                    }

                    if (showControlCountDialog) {
                        AppDialog(
                            onDismissRequest = { showControlCountDialog = false },
                            title = { Text("设置控制点数量") },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("输入控制点数量（2~64，保持线形不变）：", fontSize = 13.sp)
                                    AppNumField(
                                        value = controlCountInput,
                                        onValueChange = { controlCountInput = it },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        label = { Text("控制点数") }
                                    )
                                }
                            },
                            confirmButton = {
                                TextButton(
                                    onClick = {
                                        val cnt = controlCountInput.trim().toIntOrNull()
                                        showControlCountDialog = false
                                        if (cnt != null) {
                                            applyTargetControlPointCount(cnt)
                                        }
                                    }
                                ) {
                                    Text("确定")
                                }
                            },
                            dismissButton = {
                                TextButton(onClick = { showControlCountDialog = false }) {
                                    Text("取消")
                                }
                            }
                        )
                    }

                    if (showPieceMoveDialog) {
                        AppDialog(
                            onDismissRequest = { showPieceMoveDialog = false },
                            title = { Text("裁片平移（${currentUnit.label}）") },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("方式一：按单向距离平移", fontSize = 12.sp, color = Color(0xFF94A3B8))
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        MoveDirection4.entries.forEach { d ->
                                            val sel = pieceMoveDir == d
                                            Button(
                                                onClick = { pieceMoveDir = d },
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = if (sel) Color(0xFF2563EB) else Color(0xFF1F2937),
                                                    contentColor = if (sel) Color.White else Color(0xFFE5E7EB)
                                                )
                                            ) {
                                                Text(d.label, fontSize = 12.sp)
                                            }
                                        }
                                    }
                                    AppNumField(
                                        value = pieceMoveDistInput,
                                        onValueChange = { pieceMoveDistInput = it },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        label = { Text("平移距离 (${currentUnit.label})") }
                                    )
                                    Text("方式二：按 X / Y 增量平移（可留空）", fontSize = 12.sp, color = Color(0xFF94A3B8))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        AppNumField(
                                            value = pieceMoveXInput,
                                            onValueChange = { pieceMoveXInput = it },
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            label = { Text("ΔX") },
                                            modifier = Modifier.weight(1f)
                                        )
                                        AppNumField(
                                            value = pieceMoveYInput,
                                            onValueChange = { pieceMoveYInput = it },
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            label = { Text("ΔY") },
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            },
                            confirmButton = {
                                TextButton(
                                    onClick = {
                                        val distVal = pieceMoveDistInput.trim().toFloatOrNull()
                                        val dxIn = pieceMoveXInput.trim().toFloatOrNull()
                                        val dyIn = pieceMoveYInput.trim().toFloatOrNull()
                                        showPieceMoveDialog = false
                                        if (dxIn != null || dyIn != null) {
                                            moveGroupByDelta(dxIn ?: 0f, dyIn ?: 0f)
                                        } else if (distVal != null) {
                                            moveGroupByDelta(pieceMoveDir.ux * distVal, pieceMoveDir.uy * distVal)
                                        }
                                    }
                                ) {
                                    Text("确定")
                                }
                            },
                            dismissButton = {
                                TextButton(onClick = { showPieceMoveDialog = false }) {
                                    Text("取消")
                                }
                            }
                        )
                    }

                    if (showPieceRotateDialog) {
                        val quickAngles = listOf(15f, 30f, 45f, 90f, 180f, -90f)
                        AppDialog(
                            onDismissRequest = { showPieceRotateDialog = false },
                            title = { Text("旋转角度") },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("选择常用角度（正值为逆时针）：", fontSize = 13.sp)
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        quickAngles.take(3).forEach { ang ->
                                            Button(
                                                onClick = {
                                                    showPieceRotateDialog = false
                                                    rotateGroupByAngle(ang)
                                                },
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                                            ) {
                                                Text("${ang.toInt()}°", fontSize = 12.sp)
                                            }
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        quickAngles.drop(3).forEach { ang ->
                                            Button(
                                                onClick = {
                                                    showPieceRotateDialog = false
                                                    rotateGroupByAngle(ang)
                                                },
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                                            ) {
                                                Text("${ang.toInt()}°", fontSize = 12.sp)
                                            }
                                        }
                                    }
                                }
                            },
                            confirmButton = {
                                TextButton(onClick = { showPieceRotateDialog = false }) {
                                    Text("关闭")
                                }
                            }
                        )
                    }

                    if (showPieceFlipDialog) {
                        AppDialog(
                            onDismissRequest = { showPieceFlipDialog = false },
                            title = { Text("翻转方向") },
                            text = {
                                Text("请选择翻转方向：", fontSize = 13.sp)
                            },
                            confirmButton = {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(
                                        onClick = {
                                            showPieceFlipDialog = false
                                            flipGroupAxis(flipHorizontalX = true)
                                        }
                                    ) {
                                        Text("左右翻转")
                                    }
                                    TextButton(
                                        onClick = {
                                            showPieceFlipDialog = false
                                            flipGroupAxis(flipHorizontalX = false)
                                        }
                                    ) {
                                        Text("上下翻转")
                                    }
                                }
                            },
                            dismissButton = {
                                TextButton(onClick = { showPieceFlipDialog = false }) {
                                    Text("取消")
                                }
                            }
                        )
                    }

                    if (showLineSplitDialog) {
                        // 任意开放线都可作切割线（点线工具画的优先，内部线/开放折线/直线亦可）
                        val cutLineReady = model?.entities?.any { e ->
                            (e is DxfEntity.PolylineEntity && !e.closed && e.points.size >= 2) ||
                                e is DxfEntity.LineEntity
                        } == true
                        val targetReady = selectedOuterPieceIds.isNotEmpty() ||
                            (model?.entities?.firstOrNull { it.id == selectedId } is DxfEntity.PolylineEntity)
                        AppDialog(
                            onDismissRequest = { showLineSplitDialog = false; resetSplitPick() },
                            title = { Text("线分割裁片") },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        "已点选裁片与切割线：把该裁片沿刚点选的线切成两块新裁片。请选择是否保留原裁片。",
                                        fontSize = 13.sp
                                    )
                                    Text(
                                        when {
                                            !cutLineReady -> "⚠ 未找到切割线：请画一条开放线，或确保裁片内有可用的线"
                                            !targetReady -> "⚠ 未选中裁片：请先用「选裁片」点选要切开的一块"
                                            else -> "切割线与裁片均已就绪，请选择是否保留原裁片："
                                        },
                                        fontSize = 12.sp,
                                        color = if (cutLineReady && targetReady) Color(0xFF86EFAC) else Color(0xFFFCA5A5)
                                    )
                                }
                            },
                            confirmButton = {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(
                                        enabled = cutLineReady && targetReady,
                                        onClick = {
                                            showLineSplitDialog = false
                                            splitSelectedPieceByLine(keepOriginal = true, preferCutId = splitCutEntId)
                                            resetSplitPick()
                                        }
                                    ) {
                                        Text("保留原片")
                                    }
                                    TextButton(
                                        enabled = cutLineReady && targetReady,
                                        onClick = {
                                            showLineSplitDialog = false
                                            splitSelectedPieceByLine(keepOriginal = false, preferCutId = splitCutEntId)
                                            resetSplitPick()
                                        }
                                    ) {
                                        Text("不保留")
                                    }
                                }
                            },
                            dismissButton = {
                                TextButton(onClick = { showLineSplitDialog = false; resetSplitPick() }) {
                                    Text("取消")
                                }
                            }
                        )
                    }

                    if (showSeamWidthDialog) {
                        AppDialog(
                            onDismissRequest = { showSeamWidthDialog = false },
                            title = { Text("缝份宽度（${currentUnit.label}）") },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        "正数向外加缝，负数向内缩缝，0 删除缝份线。",
                                        fontSize = 12.sp,
                                        color = Color(0xFF94A3B8)
                                    )
                                    Text(
                                        if (seamPickEdgeIdx >= 0)
                                            "单边模式：已选中第 ${seamPickEdgeIdx + 1} 条边，确定后只改这条边"
                                        else
                                            "四周模式：先在裁片边上点一下可选定单边，点内部则四周",
                                        fontSize = 12.sp,
                                        color = if (seamPickEdgeIdx >= 0) Color(0xFF38BDF8) else Color(0xFF64748B)
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        AppChip(
                                            label = "外扩",
                                            active = !seamWidthInput.trim().startsWith("-"),
                                            onClick = {
                                                seamWidthInput = seamWidthInput.trim().removePrefix("-")
                                            }
                                        )
                                        AppChip(
                                            label = "内缩",
                                            active = seamWidthInput.trim().startsWith("-"),
                                            onClick = {
                                                val bare = seamWidthInput.trim().removePrefix("-")
                                                seamWidthInput = if (bare.isEmpty()) "-0.5" else "-$bare"
                                            }
                                        )
                                    }
                                    AppNumField(
                                        value = seamWidthInput,
                                        onValueChange = { seamWidthInput = it },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth(),
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        label = { Text("缝份宽度 (${currentUnit.label})") }
                                    )
                                }
                            },
                            confirmButton = {
                                TextButton(
                                    onClick = {
                                        val v = seamWidthInput.trim().removeSuffix(".").toFloatOrNull()
                                        showSeamWidthDialog = false
                                        if (v != null) {
                                            val widthMm = v * currentUnit.mmFactor
                                            seamAllowanceMm = widthMm
                                            val curModel = model
                                            // 优先用点选边时记下的裁片，其次用当前选中实体
                                            val pickedPiece = curModel?.entities?.firstOrNull {
                                                it.id == seamPickPieceId &&
                                                    it is DxfEntity.PolylineEntity && isOuterSolidEntity(it)
                                            } as? DxfEntity.PolylineEntity
                                            val targetPiece = curModel?.entities?.firstOrNull {
                                                it.id == selectedId && it is DxfEntity.PolylineEntity && isOuterSolidEntity(it)
                                            } as? DxfEntity.PolylineEntity
                                            if (pickedPiece != null && seamPickEdgeIdx >= 0) {
                                                applySingleEdgeSeamToPiece(pickedPiece, seamPickEdgeIdx, widthMm)
                                            } else if (targetPiece != null) {
                                                applySeamAllowanceToPiece(targetPiece, widthMm)
                                            } else {
                                                val mode = if (widthMm < 0f) "向内缩" else "向外加"
                                                statusText = String.format(
                                                    Locale.US,
                                                    "已设缝份宽度 %.2f %s（%s），点裁片边加单边，点内部加四周",
                                                    abs(v),
                                                    currentUnit.label,
                                                    mode
                                                )
                                            }
                                        } else {
                                            statusText = "请输入数字，例如 1 或 -0.5"
                                        }
                                    }
                                ) {
                                    Text("确定")
                                }
                            },
                            dismissButton = {
                                TextButton(onClick = { showSeamWidthDialog = false }) {
                                    Text("取消")
                                }
                            }
                        )
                    }

                    if (showPointMoveDialog) {
                        AppDialog(
                            onDismissRequest = { showPointMoveDialog = false },
                            title = { Text("移动点（${currentUnit.label}）") },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("方式一：按单向距离移动选中点", fontSize = 12.sp, color = Color(0xFF94A3B8))
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        MoveDirection4.entries.forEach { d ->
                                            val sel = pointMoveDir == d
                                            Button(
                                                onClick = { pointMoveDir = d },
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = if (sel) Color(0xFF2563EB) else Color(0xFF1F2937),
                                                    contentColor = if (sel) Color.White else Color(0xFFE5E7EB)
                                                )
                                            ) {
                                                Text(d.label, fontSize = 12.sp)
                                            }
                                        }
                                    }
                                    AppNumField(
                                        value = pointMoveDistInput,
                                        onValueChange = { pointMoveDistInput = it },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        label = { Text("移动距离 (${currentUnit.label})") }
                                    )
                                    Text("方式二：按 X / Y 增量移动选中点（可留空）", fontSize = 12.sp, color = Color(0xFF94A3B8))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        AppNumField(
                                            value = pointMoveXInput,
                                            onValueChange = { pointMoveXInput = it },
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            label = { Text("ΔX") },
                                            modifier = Modifier.weight(1f)
                                        )
                                        AppNumField(
                                            value = pointMoveYInput,
                                            onValueChange = { pointMoveYInput = it },
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            label = { Text("ΔY") },
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            },
                            confirmButton = {
                                TextButton(
                                    onClick = {
                                        val distVal = pointMoveDistInput.trim().toFloatOrNull()
                                        val dxIn = pointMoveXInput.trim().toFloatOrNull()
                                        val dyIn = pointMoveYInput.trim().toFloatOrNull()
                                        showPointMoveDialog = false
                                        if (dxIn != null || dyIn != null) {
                                            moveSelectedPointsByDelta(dxIn ?: 0f, dyIn ?: 0f)
                                        } else if (distVal != null) {
                                            moveSelectedPointsByDelta(pointMoveDir.ux * distVal, pointMoveDir.uy * distVal)
                                        }
                                    }
                                ) {
                                    Text("确定")
                                }
                            },
                            dismissButton = {
                                TextButton(onClick = { showPointMoveDialog = false }) {
                                    Text("取消")
                                }
                            }
                        )
                    }

                    if (showShapeSizeDialog && pendingShapeAnchor != null && pendingShapeDirEnd != null) {
                        val isPieceShapeDialog = activeTool == CanvasTool.PIECE_TOOL &&
                            (activePieceSubMode == PieceToolSubMode.PIECE_RECTANGLE ||
                                activePieceSubMode == PieceToolSubMode.PIECE_CIRCLE ||
                                activePieceSubMode == PieceToolSubMode.PIECE_POLYGON)
                        val isRectDialog = (activeTool == CanvasTool.POINT_LINE_TOOL && activeLineSubMode == LineToolSubMode.RECTANGLE) ||
                            (isPieceShapeDialog && activePieceSubMode == PieceToolSubMode.PIECE_RECTANGLE)
                        val isCircDialog = (activeTool == CanvasTool.POINT_LINE_TOOL && activeLineSubMode == LineToolSubMode.CIRCLE) ||
                            (isPieceShapeDialog && activePieceSubMode == PieceToolSubMode.PIECE_CIRCLE)
                        val isPolyDialog = (activeTool == CanvasTool.POINT_LINE_TOOL && activeLineSubMode == LineToolSubMode.POLYGON) ||
                            (isPieceShapeDialog && activePieceSubMode == PieceToolSubMode.PIECE_POLYGON)

                        AppDialog(
                            onDismissRequest = {
                                showShapeSizeDialog = false
                                pendingShapeAnchor = null
                                pendingShapeDirEnd = null
                            },
                            title = {
                                Text(
                                    when {
                                        isRectDialog -> if (isPieceShapeDialog) "新建裁片-矩形 (${currentUnit.label})" else "矩形尺寸 (${currentUnit.label})"
                                        isCircDialog -> if (isPieceShapeDialog) "新建裁片-圆形 (${currentUnit.label})" else "圆形尺寸 (${currentUnit.label})"
                                        else -> if (isPieceShapeDialog) "新建裁片-多边形 (${currentUnit.label})" else "多边形尺寸 (${currentUnit.label})"
                                    }
                                )
                            },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    when {
                                        isRectDialog -> {
                                            AppNumField(
                                                value = shapeWidthInput,
                                                onValueChange = { shapeWidthInput = it },
                                                singleLine = true,
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                                label = { Text("长 / 宽 1 (${currentUnit.label})") }
                                            )
                                            AppNumField(
                                                value = shapeHeightInput,
                                                onValueChange = { shapeHeightInput = it },
                                                singleLine = true,
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                                label = { Text("长 / 宽 2 (${currentUnit.label})") }
                                            )
                                        }
                                        isCircDialog -> {
                                            AppNumField(
                                                value = shapeRadiusInput,
                                                onValueChange = { shapeRadiusInput = it },
                                                singleLine = true,
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                                label = { Text("半径 (${currentUnit.label})") }
                                            )
                                        }
                                        else -> {
                                            AppNumField(
                                                value = shapeSidesInput,
                                                onValueChange = { shapeSidesInput = it },
                                                singleLine = true,
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                                label = { Text("边数（3~64）") }
                                            )
                                            AppNumField(
                                                value = shapeRadiusInput,
                                                onValueChange = { shapeRadiusInput = it },
                                                singleLine = true,
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                                label = { Text("半径 (${currentUnit.label})") }
                                            )
                                            AppNumField(
                                                value = shapePerimeterInput,
                                                onValueChange = { shapePerimeterInput = it },
                                                singleLine = true,
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                                label = { Text("周长 (${currentUnit.label}，选填)") }
                                            )
                                        }
                                    }
                                }
                            },
                            confirmButton = {
                                TextButton(
                                    onClick = {
                                        val a = pendingShapeAnchor!!
                                        val d = pendingShapeDirEnd!!
                                        val w = shapeWidthInput.trim().toFloatOrNull()
                                        val h = shapeHeightInput.trim().toFloatOrNull()
                                        val rIn = shapeRadiusInput.trim().toFloatOrNull()
                                        val perimIn = shapePerimeterInput.trim().toFloatOrNull()
                                        val sidesIn = shapeSidesInput.trim().toIntOrNull() ?: 6
                                        showShapeSizeDialog = false
                                        pendingShapeAnchor = null
                                        pendingShapeDirEnd = null

                                        if (isPieceShapeDialog) {
                                            val effR = rIn ?: if (perimIn != null && perimIn > 0f) {
                                                if (isCircDialog) perimIn / (2f * PI.toFloat()) else radiusFromPolygonPerimeter(perimIn, sidesIn)
                                            } else null
                                            commitCreatedPieceShape(
                                                pieceSubMode = activePieceSubMode,
                                                anchor = a,
                                                dirEnd = d,
                                                rectLen = w,
                                                rectWid = h,
                                                circleRadius = effR,
                                                polySides = sidesIn
                                            )
                                        } else {
                                            when (activeLineSubMode) {
                                                LineToolSubMode.RECTANGLE -> commitCreatedShape(
                                                    lineSubMode = LineToolSubMode.RECTANGLE,
                                                    anchor = a,
                                                    dirEnd = d,
                                                    rectLen = w,
                                                    rectWid = h
                                                )
                                                LineToolSubMode.CIRCLE -> commitCreatedShape(
                                                    lineSubMode = LineToolSubMode.CIRCLE,
                                                    anchor = a,
                                                    dirEnd = d,
                                                    circleRadius = rIn
                                                )
                                                LineToolSubMode.POLYGON -> {
                                                    val effR = rIn ?: if (perimIn != null && perimIn > 0f) {
                                                        radiusFromPolygonPerimeter(perimIn, sidesIn)
                                                    } else null
                                                    commitCreatedShape(
                                                        lineSubMode = LineToolSubMode.POLYGON,
                                                        anchor = a,
                                                        dirEnd = d,
                                                        circleRadius = effR,
                                                        polySides = sidesIn
                                                    )
                                                }
                                                else -> Unit
                                            }
                                        }
                                    }
                                ) {
                                    Text("生成")
                                }
                            },
                            dismissButton = {
                                TextButton(
                                    onClick = {
                                        showShapeSizeDialog = false
                                        pendingShapeAnchor = null
                                        pendingShapeDirEnd = null
                                    }
                                ) {
                                    Text("取消")
                                }
                            }
                        )
                    }

                    if (showDrawDimensionDialog) {
                        AppDialog(
                            onDismissRequest = {
                                showDrawDimensionDialog = false
                                pendingPolylineStartA = null
                                pendingPolylineStartB = null
                                pendingPolylineDist = null
                            },
                            title = { Text("输入尺寸或 X / Y（${currentUnit.label}）") },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        "线长支持正负值（顺/逆方向沿线走）；X/Y 留空则按线长生成：",
                                        fontSize = 12.sp,
                                        color = Color(0xFF94A3B8)
                                    )
                                    AppNumField(
                                        value = drawLengthInput,
                                        onValueChange = { drawLengthInput = it },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        label = { Text("线长 (${currentUnit.label}，可正负)") }
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        AppNumField(
                                            value = drawDxInput,
                                            onValueChange = { drawDxInput = it },
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            label = { Text("X 增量") },
                                            modifier = Modifier.weight(1f)
                                        )
                                        AppNumField(
                                            value = drawDyInput,
                                            onValueChange = { drawDyInput = it },
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            label = { Text("Y 增量") },
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            },
                            confirmButton = {
                                TextButton(
                                    onClick = {
                                        val lenVal = drawLengthInput.trim().toFloatOrNull()
                                        val dxVal = drawDxInput.trim().toFloatOrNull()
                                        val dyVal = drawDyInput.trim().toFloatOrNull()
                                        showDrawDimensionDialog = false
                                        val current = model
                                        if (current != null && pendingPolylineStartA != null && pendingPolylineStartB != null && lenVal != null) {
                                            val pA = pendingPolylineStartA!!
                                            val pB = pendingPolylineStartB!!
                                            pendingPolylineStartA = null
                                            pendingPolylineStartB = null
                                            pendingPolylineDist = lenVal
                                            val dx = pB.x - pA.x
                                            val dy = pB.y - pA.y
                                            val segLen = hypot(dx, dy)
                                            if (segLen > 1e-4f) {
                                                val pC = Pt2D(pA.x + (dx / segLen) * lenVal, pA.y + (dy / segLen) * lenVal)
                                                val defaultZipEntry = zipSession?.entries?.firstOrNull { it.parsedAsText }?.name
                                                val chosenStyle = activePolylineLineStyle
                                                val newPoly = DxfEntity.PolylineEntity(
                                                    id = nextEntityId++,
                                                    layer = buildStyleLayerName("CUSTOM_LINE", chosenStyle),
                                                    points = listOf(pA, pC),
                                                    closed = false,
                                                    isInternal = chosenStyle == PolylineLineStyle.DASHED,
                                                    colorArgb = activeColorPreset.color.toArgb(),
                                                    dxfColorIndex = activeColorPreset.dxfColorIndex,
                                                    controlPoints = listOf(pA, pC),
                                                    arcControlFlags = listOf(false, false),
                                                    isSmoothArc = false,
                                                    sourceZipEntry = defaultZipEntry,
                                                    lineStyle = chosenStyle,
                                                    strokeWidthPx = activeLineThickness.pxWidth,
                                                    ownerPieceId = findContainingPieceIdForPoints(listOf(pA, pC), current.entities)
                                                )
                                                commitModelChange(current.copy(entities = current.entities + newPoly))
                                                selectedId = newPoly.id
                                                drawPoints = emptyList()
                                                statusText = String.format(Locale.US, "已生成定长线 %.2f %s", lenVal, currentUnit.label)
                                                return@TextButton
                                            }
                                        }
                                        pendingPolylineStartA = null
                                        pendingPolylineStartB = null
                                        applyDimensionOrXyInDrawing(lenVal, dxVal, dyVal)
                                    }
                                ) {
                                    Text("确定")
                                }
                            },
                            dismissButton = {
                                TextButton(
                                    onClick = {
                                        showDrawDimensionDialog = false
                                        pendingPolylineStartA = null
                                        pendingPolylineStartB = null
                                        pendingPolylineDist = null
                                    }
                                ) {
                                    Text("取消")
                                }
                            }
                        )
                    }

                    // ===== 点放码弹窗：各尺码 X/Y 档差 =====
                    if (showGradePointDialog) {
                        val pieceName = pieceInfoMap[gradeTargetPieceId]?.name ?: "裁片"
                        val uLabel = currentUnit.label
                        val allSizes = model?.sizeOrder ?: emptyList()
                        val baseSize = effectiveBaseSize
                        val baseIdx = allSizes.indexOf(baseSize)
                        fun fillGradeByStep() {
                            val sx = gradeStepXInput.trim().toFloatOrNull() ?: 0f
                            val sy = gradeStepYInput.trim().toFloatOrNull() ?: 0f
                            val next = mutableMapOf<String, Pair<String, String>>()
                            allSizes.filter { it != baseSize }.forEach { size ->
                                val step = (allSizes.indexOf(size) - baseIdx).toFloat()
                                next[size] = String.format(Locale.US, "%.2f", sx * step) to
                                    String.format(Locale.US, "%.2f", sy * step)
                            }
                            gradeSizeInputs = next
                        }
                        AppDialog(
                            onDismissRequest = { showGradePointDialog = false },
                            title = { Text("点放码：$pieceName 第${gradeTargetPointIdx + 1}点") },
                            text = {
                                Column(
                                    modifier = Modifier
                                        .heightIn(max = 380.dp)
                                        .verticalScroll(rememberScrollState()),
                                    verticalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Text(
                                        "各尺码相对基准码($baseSize)的 X/Y 档差（$uLabel）。已按预填：",
                                        fontSize = 11.sp,
                                        color = Color(0xFF94A3B8)
                                    )
                                    // 一键等差：输入相邻码步长，按码序自动填满
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text("步长", fontSize = 11.sp, color = Color(0xFFFDE68A), modifier = Modifier.width(30.dp))
                                        AppNumField(
                                            value = gradeStepXInput,
                                            onValueChange = { gradeStepXInput = it },
                                            singleLine = true,
                                            modifier = Modifier.weight(1f),
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            label = { Text("X/$uLabel") }
                                        )
                                        AppNumField(
                                            value = gradeStepYInput,
                                            onValueChange = { gradeStepYInput = it },
                                            singleLine = true,
                                            modifier = Modifier.weight(1f),
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            label = { Text("Y/$uLabel") }
                                        )
                                        TextButton(onClick = { fillGradeByStep() }) { Text("一键等差") }
                                    }
                                    allSizes.filter { it != baseSize }.forEach { size ->
                                        val inp = gradeSizeInputs[size] ?: ("0" to "0")
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Text(size, fontSize = 13.sp, color = Color(0xFFFDE68A), modifier = Modifier.width(40.dp))
                                            AppNumField(
                                                value = inp.first,
                                                onValueChange = { v ->
                                                    gradeSizeInputs = gradeSizeInputs.toMutableMap().apply {
                                                        put(size, v to (gradeSizeInputs[size]?.second ?: "0"))
                                                    }
                                                },
                                                singleLine = true,
                                                modifier = Modifier.weight(1f),
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                                label = { Text("X($uLabel)") }
                                            )
                                            AppNumField(
                                                value = inp.second,
                                                onValueChange = { v ->
                                                    gradeSizeInputs = gradeSizeInputs.toMutableMap().apply {
                                                        put(size, (gradeSizeInputs[size]?.first ?: "0") to v)
                                                    }
                                                },
                                                singleLine = true,
                                                modifier = Modifier.weight(1f),
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                                label = { Text("Y($uLabel)") }
                                            )
                                        }
                                    }
                                }
                            },
                            confirmButton = {
                                TextButton(onClick = { applyGradePointOffsets() }) {
                                    Text("确定")
                                }
                            },
                            dismissButton = {
                                TextButton(onClick = {
                                    showGradePointDialog = false
                                    gradePointMode = false
                                }) {
                                    Text("取消")
                                }
                            }
                        )
                    }

                    // ===== 线放码弹窗：各尺码垂直放码量 =====
                    if (showGradeLineDialog) {
                        val pieceName = pieceInfoMap[gradeTargetPieceId]?.name ?: "裁片"
                        val uLabel = currentUnit.label
                        val allSizes = model?.sizeOrder ?: emptyList()
                        val baseSize = effectiveBaseSize
                        val baseIdx = allSizes.indexOf(baseSize)
                        fun fillLineGradeByStep() {
                            val step = gradeStepXInput.trim().toFloatOrNull() ?: 0f
                            val next = mutableMapOf<String, Pair<String, String>>()
                            allSizes.filter { it != baseSize }.forEach { size ->
                                val n = (allSizes.indexOf(size) - baseIdx).toFloat()
                                next[size] = String.format(Locale.US, "%.2f", step * n) to "0"
                            }
                            gradeSizeInputs = next
                        }
                        AppDialog(
                            onDismissRequest = { showGradeLineDialog = false },
                            title = { Text("线放码：$pieceName 第${(gradeTargetSegment?.second ?: -1) + 1}边") },
                            text = {
                                Column(
                                    modifier = Modifier
                                        .heightIn(max = 380.dp)
                                        .verticalScroll(rememberScrollState()),
                                    verticalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Text(
                                        "各尺码相对基准码($baseSize)的垂直放码量（$uLabel，外正内负）：",
                                        fontSize = 11.sp,
                                        color = Color(0xFF94A3B8)
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text("步长", fontSize = 11.sp, color = Color(0xFFFDE68A), modifier = Modifier.width(30.dp))
                                        AppNumField(
                                            value = gradeStepXInput,
                                            onValueChange = { gradeStepXInput = it },
                                            singleLine = true,
                                            modifier = Modifier.weight(1f),
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            label = { Text("放码量/$uLabel") }
                                        )
                                        TextButton(onClick = { fillLineGradeByStep() }) { Text("一键等差") }
                                    }
                                    allSizes.filter { it != baseSize }.forEach { size ->
                                        val inp = gradeSizeInputs[size] ?: ("0" to "0")
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Text(size, fontSize = 13.sp, color = Color(0xFFFDE68A), modifier = Modifier.width(40.dp))
                                            AppNumField(
                                                value = inp.first,
                                                onValueChange = { v ->
                                                    gradeSizeInputs = gradeSizeInputs.toMutableMap().apply {
                                                        put(size, v to (gradeSizeInputs[size]?.second ?: "0"))
                                                    }
                                                },
                                                singleLine = true,
                                                modifier = Modifier.weight(1f),
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                                label = { Text("放码量($uLabel)") }
                                            )
                                        }
                                    }
                                }
                            },
                            confirmButton = {
                                TextButton(onClick = { applyGradeLineOffsets() }) {
                                    Text("确定")
                                }
                            },
                            dismissButton = {
                                TextButton(onClick = {
                                    showGradeLineDialog = false
                                    gradeLineMode = false
                                }) {
                                    Text("取消")
                                }
                            }
                        )
                    }

                    // ===== 裁片信息编辑弹窗（双击裁片打开）=====
                    if (showPieceInfoDialog) {
                        AppDialog(
                            onDismissRequest = { showPieceInfoDialog = false },
                            title = { Text("裁片信息") },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        AppNumField(
                                            value = editPieceName,
                                            onValueChange = { editPieceName = it },
                                            singleLine = true,
                                            modifier = Modifier.weight(1f),
                                            label = { Text("裁片名") }
                                        )
                                        AppNumField(
                                            value = editPieceSize,
                                            onValueChange = { editPieceSize = it },
                                            singleLine = true,
                                            modifier = Modifier.weight(1f),
                                            label = { Text("尺码") }
                                        )
                                    }
                                    AppNumField(
                                        value = editPieceFabric,
                                        onValueChange = { editPieceFabric = it },
                                        singleLine = true,
                                        label = { Text("面料") }
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        AppNumField(
                                            value = editPieceQty,
                                            onValueChange = { editPieceQty = it },
                                            singleLine = true,
                                            modifier = Modifier.width(90.dp),
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                            label = { Text("裁片数量") }
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Checkbox(
                                                checked = editPiecePairFlip,
                                                onCheckedChange = { editPiecePairFlip = it }
                                            )
                                            Text("1对X翻转", fontSize = 12.sp, color = Color(0xFF94A3B8))
                                            if (editPiecePairFlip) {
                                                AppNumField(
                                                    value = editPiecePairCount,
                                                    onValueChange = { editPiecePairCount = it },
                                                    singleLine = true,
                                                    modifier = Modifier.width(64.dp),
                                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                                    label = { Text("X") }
                                                )
                                            }
                                        }
                                    }
                                    Text("布纹线", fontSize = 12.sp, color = Color(0xFF94A3B8))
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        // 编号必须与绘制逻辑一致：0=原纸版 1=水平 2=垂直 3=手动
                                        listOf("原纸版" to 0, "水平" to 1, "垂直" to 2, "手动" to 3).forEach { (gLabel, gv) ->
                                            AppChip(
                                                label = gLabel,
                                                active = editPieceGrainMode == gv,
                                                dotColor = if (editPieceGrainMode == gv) Color(0xFFF59E0B) else Color(0xFF475569),
                                                onClick = { editPieceGrainMode = gv }
                                            )
                                        }
                                        if (editPieceGrainMode == 3) {
                                            AppNumField(
                                                value = editPieceGrainAngle,
                                                onValueChange = { editPieceGrainAngle = it },
                                                singleLine = true,
                                                modifier = Modifier.width(90.dp),
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                                label = { Text("角度(度)") }
                                            )
                                        }
                                    }
                                }
                            },
                            confirmButton = {
                                TextButton(onClick = { applyPieceInfoEdit() }) {
                                    Text("确定")
                                }
                            },
                            dismissButton = {
                                TextButton(onClick = { showPieceInfoDialog = false }) {
                                    Text("取消")
                                }
                            }
                        )
                    }

                    if (showAddPointDimDialog) {
                        AppDialog(
                            onDismissRequest = { showAddPointDimDialog = false },
                            title = { Text("按尺寸增加点（${currentUnit.label}）") },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        "输入距离后，点选起始端点再点选要加点的线（支持正负方向）：",
                                        fontSize = 12.sp,
                                        color = Color(0xFF94A3B8)
                                    )
                                    AppNumField(
                                        value = addPointDistInput,
                                        onValueChange = { addPointDistInput = it },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        label = { Text("距离 (${currentUnit.label})") }
                                    )
                                }
                            },
                            confirmButton = {
                                TextButton(
                                    onClick = {
                                        val dVal = addPointDistInput.trim().toFloatOrNull()
                                        showAddPointDimDialog = false
                                        if (dVal != null && abs(dVal) > 1e-5f) {
                                            pendingAddPointDist = dVal
                                            pendingAddPointEndpoint = null
                                            statusText = String.format(Locale.US, "已设距离 %.2f %s，请点选起始端点", dVal, currentUnit.label)
                                        }
                                    }
                                ) {
                                    Text("确定")
                                }
                            },
                            dismissButton = {
                                TextButton(onClick = { showAddPointDimDialog = false }) {
                                    Text("取消")
                                }
                            }
                        )
                    }

                    if (showDivideDialog) {
                        AppDialog(
                            onDismissRequest = {
                                showDivideDialog = false
                                pendingDivideSegment = null
                                pendingDivideTwoPtEnd = null
                            },
                            title = { Text("设置等分数") },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("请输入等分数（≥ 2）：", fontSize = 13.sp)
                                    AppNumField(
                                        value = divideCountInput,
                                        onValueChange = { divideCountInput = it },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        label = { Text("等分数") }
                                    )
                                }
                            },
                            confirmButton = {
                                TextButton(
                                    onClick = {
                                        val count = divideCountInput.trim().toIntOrNull()
                                        val seg = pendingDivideSegment
                                        val p1 = divideTwoPtStart
                                        val p2 = pendingDivideTwoPtEnd
                                        showDivideDialog = false
                                        pendingDivideSegment = null
                                        divideTwoPtStart = null
                                        pendingDivideTwoPtEnd = null
                                        if (count != null && count >= 2) {
                                            if (seg != null) {
                                                applyOnLineDivision(seg, count)
                                            } else if (p1 != null && p2 != null) {
                                                applyTwoPointDivision(p1, p2, count)
                                            }
                                        }
                                    }
                                ) {
                                    Text("确定")
                                }
                            },
                            dismissButton = {
                                TextButton(
                                    onClick = {
                                        showDivideDialog = false
                                        pendingDivideSegment = null
                                        pendingDivideTwoPtEnd = null
                                    }
                                ) {
                                    Text("取消")
                                }
                            }
                        )
                    }

                    // [复制弹窗] 输入偏移与份数，确认后按数值复制（方向由 X/Y 符号决定）
                    if (showCopyDialog) {
                        AppDialog(
                            onDismissRequest = { showCopyDialog = false },
                            title = { Text(if (copyDialogMode == "PIECE") "复制裁片" else "复制线条") },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(
                                        "输入偏移量（单位随当前设置，X 向右为正、Y 向上为正）与复制份数；复制到剪贴板方向由正负号决定。",
                                        fontSize = 12.sp, color = Color(0xFF475569)
                                    )
                                    OutlinedTextField(
                                        value = copyDxInput,
                                        onValueChange = { copyDxInput = it },
                                        singleLine = true,
                                        label = { Text("ΔX（水平偏移）") }
                                    )
                                    OutlinedTextField(
                                        value = copyDyInput,
                                        onValueChange = { copyDyInput = it },
                                        singleLine = true,
                                        label = { Text("ΔY（垂直偏移）") }
                                    )
                                    OutlinedTextField(
                                        value = copyCountInput,
                                        onValueChange = { copyCountInput = it },
                                        singleLine = true,
                                        label = { Text("复制份数") }
                                    )
                                }
                            },
                            confirmButton = {
                                TextButton(
                                    onClick = {
                                        val dx = copyDxInput.trim().toFloatOrNull() ?: 0f
                                        val dy = copyDyInput.trim().toFloatOrNull() ?: 0f
                                        val cnt = copyCountInput.trim().toIntOrNull() ?: 1
                                        showCopyDialog = false
                                        if (copyDialogMode == "PIECE") copySelectedPieces(dx, dy, cnt)
                                        else copySelectedLine(dx, dy, cnt)
                                    }
                                ) { Text("确定") }
                            },
                            dismissButton = {
                                TextButton(onClick = { showCopyDialog = false }) { Text("取消") }
                            }
                        )
                    }

                    if (showInputTextDialog) {
                        AppDialog(
                            onDismissRequest = {
                                showInputTextDialog = false
                                pendingTextAnchor = null
                                editingTextId = -1
                            },
                            title = { Text(if (editingTextId >= 0) "编辑文字内容" else "输入文字内容") },
                            text = {
                                OutlinedTextField(
                                    value = textInputContent,
                                    onValueChange = { textInputContent = it },
                                    singleLine = false,
                                    label = { Text("文字") }
                                )
                            },
                            confirmButton = {
                                TextButton(
                                    onClick = {
                                        val content = textInputContent.trim()
                                        val anchor = pendingTextAnchor
                                        val editId = editingTextId
                                        showInputTextDialog = false
                                        pendingTextAnchor = null
                                        pendingTextPieceId = -1
                                        editingTextId = -1
                                        val current = model
                                        if (content.isNotEmpty() && editId >= 0) {
                                            updateTextEntity(editId, newContent = content)
                                            statusText = "已更新文字: $content"
                                        } else if (content.isNotEmpty() && anchor != null && current != null) {
                                            val defaultZipEntry = zipSession?.entries?.firstOrNull { it.parsedAsText }?.name
                                            val newText = DxfEntity.TextEntity(
                                                id = nextEntityId++,
                                                layer = "USER_TEXT",
                                                position = anchor,
                                                text = content,
                                                height = (10f / currentUnit.mmFactor).coerceAtLeast(0.1f),
                                                rotationDeg = 0f,
                                                isInternal = false,
                                                colorArgb = activeColorPreset.color.toArgb(),
                                                dxfColorIndex = activeColorPreset.dxfColorIndex,
                                                sourceZipEntry = defaultZipEntry,
                                                ownerPieceId = if (pendingTextPieceId >= 0) pendingTextPieceId
                                                    else findContainingPieceIdForPoints(listOf(anchor), current.entities),
                                                userText = true
                                            )
                                            commitModelChange(current.copy(entities = current.entities + newText))
                                            selectedId = newText.id
                                            showTexts = true
                                            // 不再自动居中：文字留在所点裁片位置，避免"跑到画面中心"
                                            statusText = "已添加文字: $content（双击文字改颜色与大小）"
                                        }
                                    }
                                ) {
                                    Text("确定")
                                }
                            },
                            dismissButton = {
                                TextButton(
                                    onClick = {
                                        showInputTextDialog = false
                                        pendingTextAnchor = null
                                        pendingTextPieceId = -1
                                    }
                                ) {
                                    Text("取消")
                                }
                            }
                        )
                    }

                    if (showTextPropDialog) {
                        AppDialog(
                            onDismissRequest = { showTextPropDialog = false },
                            title = { Text("文字") },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    OutlinedTextField(
                                        value = propTextContentInput,
                                        onValueChange = { propTextContentInput = it },
                                        singleLine = false,
                                        maxLines = 4,
                                        label = { Text("文字内容") }
                                    )
                                    Text("颜色", fontSize = 12.sp, color = Color(0xFF94A3B8))
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        DrawColorPreset.entries.chunked(5).forEach { rowPresets ->
                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                rowPresets.forEach { preset ->
                                                    AppChip(
                                                        label = preset.label,
                                                        active = propTextColorPreset == preset,
                                                        dotColor = preset.color,
                                                        onClick = { propTextColorPreset = preset }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        AppNumField(
                                            value = propTextHeightInput,
                                            onValueChange = { propTextHeightInput = it },
                                            singleLine = true,
                                            modifier = Modifier.weight(1f),
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            label = { Text("字高(${currentUnit.label})") }
                                        )
                                        AppNumField(
                                            value = propTextRotInput,
                                            onValueChange = { propTextRotInput = it },
                                            singleLine = true,
                                            modifier = Modifier.weight(1f),
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            label = { Text("旋转(度)") }
                                        )
                                    }
                                    Text(
                                        "双击画布上的文字可直接编辑内容、改颜色与大小。",
                                        fontSize = 11.sp,
                                        color = Color(0xFF94A3B8)
                                    )
                                }
                            },
                            confirmButton = {
                                TextButton(
                                    onClick = {
                                        val hVal = propTextHeightInput.trim().toFloatOrNull()
                                        val rVal = propTextRotInput.trim().toFloatOrNull()
                                        val safeH = hVal?.coerceIn(0.2f, 200f)
                                        val safeR = rVal?.let { it % 360f }
                                        val newContent = propTextContentInput.trim()
                                        val targetId = propTextId
                                        showTextPropDialog = false
                                        if (targetId >= 0) {
                                            updateTextEntity(
                                                textId = targetId,
                                                newContent = newContent.ifEmpty { null },
                                                newColor = propTextColorPreset,
                                                newHeight = safeH,
                                                newRot = safeR
                                            )
                                            statusText = "文字已更新"
                                        }
                                    }
                                ) {
                                    Text("确定")
                                }
                            },
                            dismissButton = {
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    TextButton(
                                        onClick = {
                                            val targetId = propTextId
                                            showTextPropDialog = false
                                            if (targetId >= 0) {
                                                pendingTextMoveId = targetId
                                                statusText = "移动文字：双击画布选择新位置"
                                            }
                                        }
                                    ) {
                                        Text("移动")
                                    }
                                    TextButton(
                                        onClick = {
                                            val targetId = propTextId
                                            showTextPropDialog = false
                                            if (targetId >= 0) copyTextEntity(targetId)
                                        }
                                    ) {
                                        Text("复制")
                                    }
                                    TextButton(
                                        onClick = {
                                            showTextPropDialog = false
                                            if (propTextId >= 0) deleteTextEntity(propTextId)
                                        }
                                    ) {
                                        Text("删除文字")
                                    }
                                    TextButton(onClick = { showTextPropDialog = false }) {
                                        Text("取消")
                                    }
                                }
                            }
                        )
                    }

                    if (showFillAlphaDialog) {
                        val alphaOptions = listOf(
                            0.20f to "20%",
                            0.40f to "40%",
                            0.60f to "60%",
                            0.80f to "80%"
                        )
                        AppDialog(
                            onDismissRequest = { showFillAlphaDialog = false },
                            title = { Text("裁片填色") },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text("填色方式：", fontSize = 13.sp, color = Color(0xFF94A3B8))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        listOf(0 to "按裁片（每片不同色）", 1 to "按面料（同料同色）").forEach { (mode, label) ->
                                            val sel = pieceFillMode == mode
                                            Button(
                                                onClick = {
                                                    pieceFillMode = mode
                                                    showPieceColorFill = true
                                                },
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = if (sel) Color(0xFF2563EB) else Color(0xFF1F2937),
                                                    contentColor = if (sel) Color.White else Color(0xFFE5E7EB)
                                                )
                                            ) {
                                                Text(label, fontSize = 12.sp)
                                            }
                                        }
                                    }
                                    Text("填色透明度（默认 40%）：", fontSize = 13.sp, color = Color(0xFF94A3B8))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        alphaOptions.forEach { (alphaVal, pctLabel) ->
                                            val sel = abs(pieceFillAlpha - alphaVal) < 0.02f
                                            Button(
                                                onClick = {
                                                    pieceFillAlpha = alphaVal
                                                    showPieceColorFill = true
                                                    statusText = "裁片填色开（${if (pieceFillMode == 1) "按面料" else "按裁片"}，透明度 $pctLabel）"
                                                },
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = if (sel) Color(0xFF2563EB) else Color(0xFF1F2937),
                                                    contentColor = if (sel) Color.White else Color(0xFFE5E7EB)
                                                )
                                            ) {
                                                Text(pctLabel, fontSize = 12.sp)
                                            }
                                        }
                                    }
                                }
                            },
                            confirmButton = {
                                TextButton(onClick = { showFillAlphaDialog = false }) {
                                    Text("关闭")
                                }
                            }
                        )
                    }

                    // 吸附半径选择弹窗（双击底部“吸附”按钮打开），默认 10
                    if (showSnapDialog) {
                        val snapOptions = listOf(5, 10, 20)
                        AppDialog(
                            onDismissRequest = { showSnapDialog = false },
                            title = { Text("吸附半径") },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("请选择吸附半径（默认 10）：", fontSize = 13.sp)
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        snapOptions.forEach { snapVal ->
                                            val sel = snapRadiusValue == snapVal
                                            Button(
                                                onClick = {
                                                    snapRadiusValue = snapVal
                                                    snapEnabled = true
                                                    showSnapDialog = false
                                                    statusText = "吸附半径已设为 $snapVal"
                                                },
                                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = if (sel) Color(0xFF2563EB) else Color(0xFF1F2937),
                                                    contentColor = if (sel) Color.White else Color(0xFFE5E7EB)
                                                )
                                            ) {
                                                Text("$snapVal", fontSize = 12.sp)
                                            }
                                        }
                                    }
                                }
                            },
                            confirmButton = {
                                TextButton(onClick = { showSnapDialog = false }) {
                                    Text("关闭")
                                }
                            }
                        )
                    }

                    Box(modifier = Modifier.fillMaxSize()) {
                        CadCanvasView(
                            model = model,
                            selectedId = selectedId,
                            lockedPieceGroupIds = lockedPieceGroupIds,
                            activePieceSubMode = activePieceSubMode,
                            onSelectPieceByTap = { pt -> selectPieceAtTap(pt) },
                            onSelectPiecePivotByTap = { pt, snapR -> selectPiecePivotAtTap(pt, snapR) },
                            onSeamAllowanceTap = { pt, hitTol -> handleSeamAllowanceTap(pt, hitTol) },
                            selectedSegIndex = selectedSegIndex,
                            onDoubleTapDialogPrompt = { rawTap ->
                                val current = model ?: return@CadCanvasView
                                when (activeTool) {
                                    CanvasTool.PIECE_TOOL -> {
                                        when (activePieceSubMode) {
                                            PieceToolSubMode.SELECT_PIECE -> {
                                                // 双击裁片：打开裁片信息编辑弹窗（名称/尺码/面料/数量/布纹线）
                                                val visibleEnts = if (gradedVisibleIds != null) {
                                                    current.entities.filter { it.id in gradedVisibleIds }
                                                } else {
                                                    current.entities
                                                }
                                                val hitInfo = findContainingPieceAtPoint(rawTap, visibleEnts, 3.0f)
                                                if (hitInfo != null) {
                                                    openPieceInfoDialog(hitInfo.id)
                                                } else {
                                                    statusText = "双击裁片可编辑裁片信息；未命中裁片"
                                                }
                                            }
                                            PieceToolSubMode.POINT_TO_POINT -> {
                                                if (selectedId >= 0 || lockedPieceGroupIds.isNotEmpty()) {
                                                    pieceMoveXInput = ""
                                                    pieceMoveYInput = ""
                                                    pieceMoveDistInput = ""
                                                    showPieceMoveDialog = true
                                                } else {
                                                    statusText = "请先点选裁片"
                                                }
                                            }
                                            PieceToolSubMode.ROTATE_PIECE -> {
                                                if (selectedId >= 0 || lockedPieceGroupIds.isNotEmpty()) {
                                                    showPieceRotateDialog = true
                                                } else {
                                                    statusText = "请先点选裁片"
                                                }
                                            }
                                            PieceToolSubMode.FLIP_PIECE -> {
                                                if (selectedId >= 0 || lockedPieceGroupIds.isNotEmpty()) {
                                                    showPieceFlipDialog = true
                                                } else {
                                                    statusText = "请先点选裁片"
                                                }
                                            }
                                            PieceToolSubMode.ALIGN_PIECE -> {
                                                if (selectedId >= 0 || lockedPieceGroupIds.isNotEmpty()) {
                                                    pieceMoveXInput = ""
                                                    pieceMoveYInput = ""
                                                    pieceMoveDistInput = ""
                                                    showPieceMoveDialog = true
                                                }
                                            }
                                            PieceToolSubMode.PIECE_RECTANGLE,
                                            PieceToolSubMode.PIECE_CIRCLE,
                                            PieceToolSubMode.PIECE_POLYGON -> {
                                                if (isPointInsideAnyPieceOrSeam(rawTap, current.entities, 2.5f)) {
                                                    statusText = "新建裁片只能在空白区域操作"
                                                } else {
                                                    pendingShapeAnchor = rawTap
                                                    pendingShapeDirEnd = Pt2D(rawTap.x + 100f, rawTap.y + 100f)
                                                    shapeWidthInput = ""
                                                    shapeHeightInput = ""
                                                    shapeRadiusInput = ""
                                                    shapePerimeterInput = ""
                                                    shapeSidesInput = "6"
                                                    showShapeSizeDialog = true
                                                }
                                            }
                                            PieceToolSubMode.SEAM_ALLOWANCE -> {
                                                seamWidthInput = String.format(Locale.US, "%.1f", seamAllowanceMm / currentUnit.mmFactor)
                                                showSeamWidthDialog = true
                                            }
                                            PieceToolSubMode.SEAM_SWAP -> {
                                                    // 动作型：双击直接执行一次实线与缝份虚线互换
                                                    swapSeamWithOutlineForTargets()
                                            }
                                        }
                                    }
                                    CanvasTool.POINT_LINE_TOOL -> {
                                        when (activeLineSubMode) {
                                            LineToolSubMode.SELECT_LINE -> {
                                                val targetPoly = current.entities.firstOrNull {
                                                    it.id == selectedId && it is DxfEntity.PolylineEntity
                                                } as? DxfEntity.PolylineEntity
                                                if (targetPoly != null) {
                                                    val curCnt = if (targetPoly.controlPoints.isNotEmpty()) {
                                                        targetPoly.controlPoints.size
                                                    } else {
                                                        targetPoly.points.size
                                                    }
                                                    controlCountInput = curCnt.toString()
                                                    showControlCountDialog = true
                                                } else {
                                                    statusText = "请先选中一条折线/曲线再双击设控制点数"
                                                }
                                            }
                                            LineToolSubMode.MOVE_POINTS -> {
                                                pointMoveXInput = ""
                                                pointMoveYInput = ""
                                                pointMoveDistInput = ""
                                                showPointMoveDialog = true
                                            }
                                            LineToolSubMode.ADD_BY_TAP -> {
                                                addPointDistInput = ""
                                                showAddPointDimDialog = true
                                            }
                                            LineToolSubMode.POLYLINE -> {
                                                drawLengthInput = ""
                                                drawDxInput = ""
                                                drawDyInput = ""
                                                showDrawDimensionDialog = true
                                            }
                                            LineToolSubMode.RECTANGLE,
                                            LineToolSubMode.CIRCLE,
                                            LineToolSubMode.POLYGON -> {
                                                if (findContainingPieceAtPoint(rawTap, current.entities, 2.5f) == null) {
                                                    statusText = "起点必须在裁片内部"
                                                } else {
                                                    pendingShapeAnchor = rawTap
                                                    pendingShapeDirEnd = Pt2D(rawTap.x + 80f, rawTap.y + 80f)
                                                    shapeWidthInput = ""
                                                    shapeHeightInput = ""
                                                    shapeRadiusInput = ""
                                                    shapePerimeterInput = ""
                                                    shapeSidesInput = "6"
                                                    showShapeSizeDialog = true
                                                }
                                            }
                                            else -> Unit
                                        }
                                    }
                                    CanvasTool.TEXT_TOOL -> {
                                        // 文字移动模式：双击画布把待移动文字放到该点，并归属该处裁片
                                        if (pendingTextMoveId >= 0) {
                                            val moveId = pendingTextMoveId
                                            pendingTextMoveId = -1
                                            val ownerId = findContainingPieceIdForPoints(listOf(rawTap), current.entities)
                                            updateTextEntity(moveId, newPosition = rawTap, newOwnerPieceId = ownerId)
                                            statusText = "文字已移动到新位置"
                                            return@CadCanvasView
                                        }
                                        val hitText = current.entities.filterIsInstance<DxfEntity.TextEntity>()
                                            .firstOrNull { te ->
                                                val tol = max(te.height * 2.5f, 2f)
                                                hypot(rawTap.x - te.position.x, rawTap.y - te.position.y) <= tol
                                            }
                                        if (hitText != null) {
                                            selectedId = hitText.id
                                            openTextPropDialog(hitText)
                                        } else {
                                            // 文字工具：先点选裁片使其激活，再在该裁片上弹窗输入文字。
                                            // 命中裁片则激活并归属；未命中任何裁片则暂不弹窗，提示先点裁片。
                                            val hitPieceId = findContainingPieceIdForPoints(listOf(rawTap), current.entities)
                                            if (hitPieceId != null && hitPieceId >= 0) {
                                                rebuildPieceSelectionFromOuterIds(current, setOf(hitPieceId))
                                                pendingTextAnchor = rawTap
                                                pendingTextPieceId = hitPieceId
                                                editingTextId = -1
                                                textInputContent = ""
                                                showInputTextDialog = true
                                            } else {
                                                statusText = "文字工具：请先点选一个裁片，再输入文字"
                                            }
                                        }
                                    }
                                    else -> Unit
                                }
                            },
                            onSelectEntity = { id, segIdx ->
                                // [按段选线] 记录点中的段索引；非点线工具的选线按整条处理
                                selectedSegIndex = if (activeTool == CanvasTool.POINT_LINE_TOOL &&
                                    activeLineSubMode == LineToolSubMode.SELECT_LINE) segIdx else -1
                                if (id >= 0) {
                                    val ent = model?.entities?.firstOrNull { it.id == id }
                                    if (activeTool == CanvasTool.POINT_LINE_TOOL && activeLineSubMode == LineToolSubMode.MOVE_LINE) {
                                        val isPieceContour = ent != null && isOuterSolidEntity(ent)
                                        if (isPieceContour) {
                                            statusText = "移线仅移动线段/曲线，不能移动裁片轮廓"
                                            return@CadCanvasView
                                        }
                                    }
                                    selectedId = id
                                    selectedControlIdx = null
                                    selectedPointIndices = emptySet()
                                    if (activeTool == CanvasTool.PIECE_TOOL) {
                                        val currentM = model
                                        if (currentM != null && ent != null) {
                                            val outerPiece = if (ent is DxfEntity.PolylineEntity && ent.points.size >= 3 && isOuterSolidEntity(ent)) {
                                                ent
                                            } else {
                                                ent.ownerPieceId?.let { oid ->
                                                    currentM.entities.firstOrNull { it.id == oid && it is DxfEntity.PolylineEntity } as? DxfEntity.PolylineEntity
                                                }
                                            }
                                            if (outerPiece != null) {
                                                val nextOuter = if (outerPiece.id in selectedOuterPieceIds) {
                                                    selectedOuterPieceIds - outerPiece.id
                                                } else {
                                                    selectedOuterPieceIds + outerPiece.id
                                                }
                                                rebuildPieceSelectionFromOuterIds(currentM, nextOuter)
                                            } else {
                                                val grp = collectPieceGroupIds(currentM.entities, ent)
                                                lockedPieceGroupIds = grp
                                                transformPivot = computeGroupAnchor(currentM.entities, grp)
                                                statusText = "已锁定图元 #$id 及关联特征（共 ${grp.size} 项）"
                                            }
                                        }
                                    } else {
                                        lockedPieceGroupIds = emptySet()
                                        transformPivot = null
                                        statusText = if (ent != null) {
                                            "已选中 #${ent.id} (${ent.layer})"
                                        } else {
                                            "已选中图元 #$id"
                                        }
                                    }
                                } else {
                                    if (activeTool == CanvasTool.PIECE_TOOL) {
                                        if (activePieceSubMode == PieceToolSubMode.SELECT_PIECE) {
                                            selectedId = -1
                                            selectedOuterPieceIds = emptySet()
                                            lockedPieceGroupIds = emptySet()
                                            transformPivot = null
                                            statusText = "选裁片：第一次点选择，第二次点取消选择，可多选"
                                        }
                                    } else {
                                        selectedId = -1
                                        selectedControlIdx = null
                                        selectedPointIndices = emptySet()
                                        lockedPieceGroupIds = emptySet()
                                        transformPivot = null
                                        statusText = "未选中图元"
                                    }
                                }
                            },
                            showTexts = showTexts,
                            showPieceColorFill = showPieceColorFill,
                            pieceFillAlpha = pieceFillAlpha,
                            pieceFillColorMap = pieceFillColorMap,
                            showEndpoints = showEndpoints,
                            showSeamAllowance = showSeamAllowance,
                            seamStyleSwappedIds = seamStyleSwappedIds,
                            snapEnabled = snapEnabled,
                            snapRadiusPx = snapRadiusValue.toFloat(),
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
                                    commitCreatedPieceShape(
                                        pieceSubMode = activePieceSubMode,
                                        anchor = p1,
                                        dirEnd = p2
                                    )
                                } else {
                                    commitCreatedShape(
                                        lineSubMode = activeLineSubMode,
                                        anchor = p1,
                                        dirEnd = p2
                                    )
                                }
                            },
                            onShapeSecondFingerPrompt = { p1, p2 ->
                                pendingShapeAnchor = p1
                                pendingShapeDirEnd = p2
                                shapeWidthInput = ""
                                shapeHeightInput = ""
                                shapeRadiusInput = ""
                                shapePerimeterInput = ""
                                shapeSidesInput = "6"
                                showShapeSizeDialog = true
                            },
                            onShapeInvalidArea = { isPieceMode ->
                                statusText = if (isPieceMode) "新建裁片只能在空白区域操作" else "起点必须在裁片内部"
                            },
                            measureSubMode = measureSubMode,
                            divideSubMode = divideSubMode,
                            selectedPointIndices = selectedPointIndices,
                            onTogglePointSelection = { idx ->
                                selectedControlIdx = idx
                                selectedPointIndices = if (idx in selectedPointIndices) {
                                    selectedPointIndices - idx
                                } else {
                                    selectedPointIndices + idx
                                }
                                statusText = "已选 ${selectedPointIndices.size} 个点（可拖移或双击按数值移动）"
                            },
                            onTapAddControlPoint = { tapWorld, hitTol ->
                                handleTapAddControlPoint(tapWorld, hitTol)
                            },
                            onTapRemoveControlPoint = { tapWorld, hitR ->
                                handleTapRemoveControlPoint(tapWorld, hitR)
                            },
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
                                if (measureStart == null || (measureStart != null && measureEnd != null)) {
                                    measureStart = pt
                                    measureEnd = null
                                    statusText = "测量起点: (${String.format(Locale.US, "%.1f", pt.x)}, ${String.format(Locale.US, "%.1f", pt.y)})"
                                } else {
                                    val startPt = measureStart!!
                                    measureEnd = pt
                                    val dist = hypot(pt.x - startPt.x, pt.y - startPt.y)
                                    measuredSegments = measuredSegments + MeasuredSegmentRef(
                                        entityId = -1,
                                        segIndex = -1,
                                        pathPoints = listOf(startPt, pt),
                                        length = dist,
                                        labelPrefix = ""
                                    )
                                    statusText = String.format(Locale.US, "两点距离: %.2f %s", dist, currentUnit.label)
                                }
                            },
                            onMeasureSegmentClick = { segRef ->
                                val already = measuredSegments.any {
                                    it.entityId == segRef.entityId &&
                                        it.segIndex == segRef.segIndex &&
                                        abs(it.length - segRef.length) < 1e-3f
                                }
                                if (already) {
                                    measuredSegments = measuredSegments.filterNot {
                                        it.entityId == segRef.entityId &&
                                            it.segIndex == segRef.segIndex &&
                                            abs(it.length - segRef.length) < 1e-3f
                                    }
                                    statusText = "已取消该线长度标注"
                                } else {
                                    measuredSegments = measuredSegments + segRef
                                    statusText = String.format(
                                        Locale.US,
                                        "%s%.2f %s",
                                        segRef.labelPrefix,
                                        segRef.length,
                                        currentUnit.label
                                    )
                                }
                            },
                            onMeasureAreaClick = { areaRef ->
                                val already = measuredAreas.any { it.id == areaRef.id }
                                if (already) {
                                    measuredAreas = measuredAreas.filterNot { it.id == areaRef.id }
                                    statusText = "已取消该区域面积标注"
                                } else {
                                    measuredAreas = measuredAreas + areaRef
                                    statusText = areaRef.label
                                }
                            },
                            onDivideSegmentClick = { segRef ->
                                pendingDivideSegment = segRef
                                pendingDivideTwoPtEnd = null
                                divideCountInput = "2"
                                showDivideDialog = true
                            },
                            onDivideTwoPointTap = { pt, hitSnap ->
                                snappedPoint = if (hitSnap) pt else null
                                val p1 = divideTwoPtStart
                                if (p1 == null) {
                                    divideTwoPtStart = pt
                                    statusText = "等分：已选第 1 点，请点选第 2 点"
                                } else {
                                    pendingDivideSegment = null
                                    pendingDivideTwoPtEnd = pt
                                    divideCountInput = "2"
                                    showDivideDialog = true
                                }
                            },
                            drawPoints = drawPoints,
                            onDrawPoint = { pt, hitSnap ->
                                val currentM = model ?: return@CadCanvasView
                                if (drawPoints.isEmpty() && findContainingPieceAtPoint(pt, currentM.entities, 2.5f) == null) {
                                    statusText = "起点必须在裁片内部"
                                    return@CadCanvasView
                                }
                                if (drawPoints.size == 1 && pendingPolylineDist == null) {
                                    val pA = drawPoints[0]
                                    drawPoints = drawPoints + pt
                                    snappedPoint = if (hitSnap) pt else null
                                    pendingPolylineStartA = pA
                                    pendingPolylineStartB = pt
                                    drawLengthInput = ""
                                    drawDxInput = ""
                                    drawDyInput = ""
                                    showDrawDimensionDialog = true
                                    return@CadCanvasView
                                }
                                snappedPoint = if (hitSnap) pt else null
                                drawPoints = drawPoints + pt
                                statusText = "折线已添加点 #${drawPoints.size}（点“完成”生成）"
                            },
                            onEditDragStart = {
                                val currentM = model
                                if (currentM != null) {
                                    undoStack = undoStack + currentM
                                    redoStack = emptyList()
                                }
                            },
                            onEditControlSelect = { idx ->
                                selectedControlIdx = idx
                                statusText = "已选中控制点 #${idx + 1}（拖动改位置，双击变弧点）"
                            },
                            onEditControlMove = { idx, newWorldPt ->
                                val currentM = model ?: return@CadCanvasView
                                val targetPoly = currentM.entities.firstOrNull {
                                    it.id == selectedId && it is DxfEntity.PolylineEntity
                                } as? DxfEntity.PolylineEntity ?: return@CadCanvasView
                                val baseCtrl = if (targetPoly.controlPoints.isNotEmpty()) {
                                    targetPoly.controlPoints.toMutableList()
                                } else {
                                    targetPoly.points.toMutableList()
                                }
                                if (idx !in baseCtrl.indices) return@CadCanvasView
                                val baseFlags = MutableList(baseCtrl.size) { i ->
                                    targetPoly.arcControlFlags.getOrElse(i) { false }
                                }
                                baseCtrl[idx] = newWorldPt
                                selectedControlIdx = idx
                                val rebuilt = rebuildEditedPolyline(targetPoly, baseCtrl, baseFlags)
                                val updatedEntities = currentM.entities.map {
                                    if (it.id == targetPoly.id) rebuilt else it
                                }
                                model = currentM.copy(entities = updatedEntities)
                            },
                            onEditEntityMoveDelta = { wdx, wdy ->
                                val currentM = model ?: return@CadCanvasView
                                if (selectedId < 0) return@CadCanvasView
                                val updatedEntities = currentM.entities.map { ent ->
                                    if (ent.id == selectedId) {
                                        transformEntity(
                                            ent = ent,
                                            dx = wdx,
                                            dy = wdy,
                                            pivot = Pt2D(0f, 0f),
                                            angleDeg = 0f
                                        )
                                    } else {
                                        ent
                                    }
                                }
                                model = currentM.copy(entities = updatedEntities)
                            },
                            onToggleControlArcPoint = { idx ->
                                toggleControlArcAtIndex(idx)
                            },
                            selectedControlIdxForArc = selectedControlIdx,
                            transformPivot = transformPivot,
                            alignPickMode = alignPickMode,
                            alignPts = alignPts,
                            onAlignPointPicked = { pickedPt ->
                                val nextPts = alignPts + pickedPt
                                alignPts = nextPts
                                when (nextPts.size) {
                                    1 -> statusText = "定位 [1/4]：已选本裁片第 1 点，请点选本裁片第 2 点"
                                    2 -> statusText = "定位 [2/4]：已选本裁片第 2 点，请点选目标第 1 点"
                                    3 -> statusText = "定位 [3/4]：已选目标第 1 点，请点选目标第 2 点"
                                    4 -> {
                                        val currentM = model
                                        val groupIds = if (lockedPieceGroupIds.isNotEmpty()) {
                                            lockedPieceGroupIds
                                        } else if (selectedId >= 0) {
                                            setOf(selectedId)
                                        } else {
                                            emptySet()
                                        }
                                        if (currentM != null && groupIds.isNotEmpty()) {
                                            val p1 = nextPts[0]
                                            val p2 = nextPts[1]
                                            val t1 = nextPts[2]
                                            val t2 = nextPts[3]
                                            val ang1 = atan2((p2.y - p1.y).toDouble(), (p2.x - p1.x).toDouble())
                                            val ang2 = atan2((t2.y - t1.y).toDouble(), (t2.x - t1.x).toDouble())
                                            val rotDeg = Math.toDegrees(ang2 - ang1).toFloat()

                                            val shadowed = ensureShadowSnapshotForGroup(currentM, groupIds)
                                            val rotatedEntities = shadowed.entities.map { ent ->
                                                if (ent.id in groupIds) {
                                                    transformEntity(ent, 0f, 0f, p1, rotDeg)
                                                } else {
                                                    ent
                                                }
                                            }
                                            val p1Rotated = rotatePointAround(p1, p1, rotDeg)
                                            val dx = t1.x - p1Rotated.x
                                            val dy = t1.y - p1Rotated.y
                                            val finalEntities = rotatedEntities.map { ent ->
                                                if (ent.id in groupIds) {
                                                    transformEntity(ent, dx, dy, Pt2D(0f, 0f), 0f)
                                                } else {
                                                    ent
                                                }
                                            }
                                            val b = computeBounds(finalEntities)
                                            commitModelChange(
                                                shadowed.copy(
                                                    entities = finalEntities,
                                                    minX = b[0],
                                                    minY = b[1],
                                                    maxX = b[2],
                                                    maxY = b[3]
                                                )
                                            )
                                            transformPivot = computeGroupAnchor(finalEntities, groupIds)
                                            statusText = String.format(Locale.US, "定位完成（旋转 %.1f° 并对齐）", rotDeg)
                                        }
                                        alignPickMode = false
                                        alignPts = emptyList()
                                    }
                                }
                            },
                            pointToPointPts = pointToPointPts,
                            onPointToPointPicked = { pickedPt ->
                                // 点平移模式下点选裁片即自动激活，无需先切到“选裁片”
                                if (pointToPointPts.isEmpty()) {
                                    val cur = model
                                    if (cur != null && selectedId < 0 && lockedPieceGroupIds.isEmpty()) {
                                        val hit = findContainingPieceAtPoint(pickedPt, cur.entities, 3.0f)
                                        if (hit != null) selectPieceAtTap(pickedPt)
                                    }
                                }
                                val nextPts = pointToPointPts + pickedPt
                                pointToPointPts = nextPts
                                if (nextPts.size == 1) {
                                    statusText = "点平移 [1/2]：已选起始点，请点选目标位置"
                                } else if (nextPts.size >= 2) {
                                    val pStart = nextPts[0]
                                    val pTarget = nextPts[1]
                                    moveGroupByDelta(pTarget.x - pStart.x, pTarget.y - pStart.y)
                                    pointToPointPts = emptyList()
                                }
                            },
                            onPieceDragStart = {
                                if (!pieceDragRecorded) {
                                    val currentM = model
                                    if (currentM != null) {
                                        undoStack = undoStack + currentM
                                        redoStack = emptyList()
                                        pieceDragRecorded = true
                                    }
                                }
                            },
                            onPieceDragDelta = { wdx, wdy ->
                                moveGroupByDelta(wdx, wdy, recordUndo = false)
                            },
                            onPieceRotateDelta = { deltaDeg ->
                                rotateGroupByAngle(deltaDeg, recordUndo = false)
                            },
                            snappedPoint = snappedPoint,
                            fitCounter = fitCounter,
                            gradedVisibleIds = gradedVisibleIds,
                            pieceInfoLabels = pieceInfoLabels,
                            pieceGrainLines = pieceGrainLines,
                            gradeColoringEnabled = showGradedMesh,
                            gradeModeActive = gradePointMode || gradeLineMode,
                            onGradeTap = { pt -> handleGradeTap(pt) },
                            symPickActive = symStage > 0,
                            onSymPickTap = { pt, tol -> onSymPickTap(pt, tol) },
                            splitPickActive = splitStage > 0,
                            onSplitPickTap = { pt, tol -> onSplitPickTap(pt, tol) }
                        )

                        // 顶部工具栏：打开 / 单位 / 居中 / 另存
                        Column(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .fillMaxWidth()
                                .statusBarsPadding()
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(modifier = Modifier.weight(1f)) {
                                    Button(
                                        onClick = { openMenuExpanded = true },
                                        shape = RoundedCornerShape(16.dp),
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = Color(0xFF4F46E5),
                                            contentColor = Color.White
                                        ),
                                        modifier = Modifier.fillMaxWidth().height(38.dp)
                                    ) {
                                        Text("打开", fontSize = 11.sp, maxLines = 1, softWrap = false)
                                    }
                                    DropdownMenu(
                                        expanded = openMenuExpanded,
                                        onDismissRequest = { openMenuExpanded = false },
                                        modifier = Modifier.background(Color(0xFF1F2937))
                                    ) {
                                        CompositionLocalProvider(LocalContentColor provides Color(0xFFE5E7EB)) {
                                        DropdownMenuItem(
                                            text = { Text("打开", color = Color.White) },
                                            onClick = {
                                                openMenuExpanded = false
                                                openDxfLauncher.launch(arrayOf("*/*"))
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("插入", color = Color.White) },
                                            onClick = {
                                                openMenuExpanded = false
                                                if (model == null) {
                                                    statusText = "插入前请先打开一个文件"
                                                } else {
                                                    insertDxfLauncher.launch(arrayOf("*/*"))
                                                }
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("取消", color = Color.White) },
                                            onClick = { openMenuExpanded = false }
                                        )
                                        }
                                    }
                                }

                                Button(
                                    onClick = {
                                        val nextU = currentUnit.next()
                                        val ratio = currentUnit.mmFactor / nextU.mmFactor
                                        currentUnit = nextU
                                        model = model?.let { scaleModel(it, ratio) }
                                        allInitialEntities = allInitialEntities.mapValues { (_, v) ->
                                            scaleModel(DxfModel(listOf(v), 0f, 0f, 1f, 1f), ratio).entities.first()
                                        }
                                        seamWidthInput = String.format(Locale.US, "%.1f", seamAllowanceMm / nextU.mmFactor)
                                        fitCounter++
                                        statusText = "单位已切换为 ${nextU.label}，已自动居中"
                                    },
                                    shape = RoundedCornerShape(16.dp),
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color(0xCC1E293B),
                                        contentColor = Color.White
                                    ),
                                    modifier = Modifier.weight(1f).height(38.dp)
                                ) {
                                    Text(
                                        text = "单位:${currentUnit.label}",
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Button(
                                    onClick = {
                                        fitCounter++
                                        statusText = "已居中显示"
                                    },
                                    enabled = model != null,
                                    shape = RoundedCornerShape(16.dp),
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color(0xCC1E293B),
                                        contentColor = Color.White,
                                        disabledContainerColor = Color(0x881E293B),
                                        disabledContentColor = Color(0xFF94A3B8)
                                    ),
                                    modifier = Modifier.weight(1f).height(38.dp)
                                ) {
                                    Text("居中", fontSize = 11.sp, maxLines = 1, softWrap = false)
                                }

                                Box(modifier = Modifier.weight(1f)) {
                                    Button(
                                        onClick = { saveAsMenuExpanded = true },
                                        enabled = model != null,
                                        shape = RoundedCornerShape(16.dp),
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = Color(0xCC1E293B),
                                            contentColor = Color.White,
                                            disabledContainerColor = Color(0x881E293B),
                                            disabledContentColor = Color(0xFF94A3B8)
                                        ),
                                        modifier = Modifier.fillMaxWidth().height(38.dp)
                                    ) {
                                        Text("另存", fontSize = 11.sp, maxLines = 1, softWrap = false)
                                    }

                                    DropdownMenu(
                                        expanded = saveAsMenuExpanded,
                                        onDismissRequest = { saveAsMenuExpanded = false },
                                        modifier = Modifier.background(Color(0xFF1F2937))
                                    ) {
                                        CompositionLocalProvider(LocalContentColor provides Color(0xFFE5E7EB)) {
                                        DropdownMenuItem(
                                            text = { Text("另存为 DXF", color = Color.White) },
                                            onClick = {
                                                saveAsMenuExpanded = false
                                                exportDxfLauncher.launch("${currentBaseFileName}_edited.dxf")
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("另存为 Gerber ZIP（暂不可用）", color = Color(0xFFCBD5E1)) },
                                            enabled = false,
                                            onClick = {
                                                saveAsMenuExpanded = false
                                                statusText = "Gerber ZIP 暂不可用"
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("另存为 PDF (1:1)", color = Color.White) },
                                            onClick = {
                                                saveAsMenuExpanded = false
                                                exportPdfLauncher.launch("${currentBaseFileName}_1to1.pdf")
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("取消", color = Color.White) },
                                            onClick = { saveAsMenuExpanded = false }
                                        )
                                        }
                                    }
                                }
                            }

                            if (pieceCountSummary.isNotEmpty()) {
                                Text(
                                    text = pieceCountSummary,
                                    color = Color(0xFF7DD3FC),
                                    fontSize = 11.sp,
                                    maxLines = 2,
                                    softWrap = true,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 4.dp)
                                )
                            }
                            Text(
                                text = statusText,
                                color = Color(0xFFCBD5E1),
                                fontSize = 11.sp,
                                maxLines = 2,
                                softWrap = true,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 4.dp)
                            )
                        }

                        // 左侧主工具栏 + 颜色/线粗 + 虚线/实线/波浪线/箭头线（在颜色选择工具下面）
                        Column(
                            modifier = Modifier
                                .align(Alignment.CenterStart)
                                .padding(start = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                            horizontalAlignment = Alignment.Start
                        ) {
                            CanvasTool.entries.forEach { tool ->
                                val label = when (tool) {
                                    CanvasTool.PIECE_TOOL -> "裁片工具"
                                    CanvasTool.POINT_LINE_TOOL -> "点线工具"
                                    CanvasTool.MEASURE -> "测量"
                                    CanvasTool.TEXT_TOOL -> "文字"
                                }
                                FloatingToolButton(
                                    label = label,
                                    active = activeTool == tool,
                                    activeColor = Color(0xFF0284C7),
                                    onClick = {
                                        activeTool = tool
                                        alignPickMode = false
                                        alignPts = emptyList()
                                        pointToPointPts = emptyList()
                                        divideTwoPtStart = null
                                        pendingDivideTwoPtEnd = null
                                        when (tool) {
                                            CanvasTool.PIECE_TOOL -> {
                                                activePieceSubMode = PieceToolSubMode.SELECT_PIECE
                                                if (selectedId >= 0) {
                                                    val currentM = model
                                                    val ent = currentM?.entities?.firstOrNull { it.id == selectedId }
                                                    if (currentM != null && ent != null) {
                                                        val outerPiece = if (ent is DxfEntity.PolylineEntity && ent.points.size >= 3 && isOuterSolidEntity(ent)) {
                                                            ent
                                                        } else {
                                                            ent.ownerPieceId?.let { oid ->
                                                                currentM.entities.firstOrNull { it.id == oid && it is DxfEntity.PolylineEntity } as? DxfEntity.PolylineEntity
                                                            }
                                                        }
                                                        if (outerPiece != null) {
                                                            rebuildPieceSelectionFromOuterIds(currentM, setOf(outerPiece.id))
                                                        } else {
                                                            val grp = collectPieceGroupIds(currentM.entities, ent)
                                                            lockedPieceGroupIds = grp
                                                            transformPivot = computeGroupAnchor(currentM.entities, grp)
                                                        }
                                                    }
                                                }
                                                statusText = "选裁片：第一次点选择，第二次点取消选择，可多选"
                                            }
                                            CanvasTool.POINT_LINE_TOOL -> {
                                                lockedPieceGroupIds = emptySet()
                                                transformPivot = null
                                                activeLineSubMode = LineToolSubMode.SELECT_LINE
                                                statusText = "点线工具：选择线 / 移线 / 折线 / 圆 / 矩形 / 多边形 / 等分 / 移动点 / 加减点"
                                            }
                                            CanvasTool.MEASURE -> {
                                                lockedPieceGroupIds = emptySet()
                                                transformPivot = null
                                                showMeasuredLabels = true
                                                measureSubMode = MeasureSubMode.TWO_POINTS
                                                statusText = "测量：点选两点测距，或切线长/面积"
                                            }
                                            CanvasTool.TEXT_TOOL -> {
                                                lockedPieceGroupIds = emptySet()
                                                transformPivot = null
                                                showTexts = true
                                                statusText = "文字：单击或双击画布输入文字"
                                            }
                                        }
                                    }
                                )
                            }

                            // 颜色选择按钮
                            Button(
                                onClick = { showColorPaletteDialog = true },
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xCC1E293B),
                                    contentColor = Color.White
                                ),
                                modifier = Modifier
                                    .width(58.dp)
                                    .height(34.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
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

                            // 线粗细切换：作用于下面所有线型（虚线/实线/波浪线/箭头线）
                            FloatingToolButton(
                                label = "粗细:${activeLineThickness.label}",
                                active = false,
                                activeColor = Color(0xFFB45309),
                                onClick = {
                                    val nextThickness = activeLineThickness.next()
                                    applyLineThicknessToSelectedOrActive(nextThickness)
                                }
                            )

                            // 虚线 / 实线 / 波浪线 / 箭头线（移到颜色选择工具下面）
                            PolylineLineStyle.entries.forEach { style ->
                                FloatingToolButton(
                                    label = style.label,
                                    active = activePolylineLineStyle == style,
                                    activeColor = Color(0xFF0D9488),
                                    onClick = { applyLineStyleToSelectedEntity(style) }
                                )
                            }

                            FloatingToolButton(
                                label = if (showSeamAllowance) "缝份显" else "缝份隐",
                                active = showSeamAllowance,
                                activeColor = Color(0xFF0D9488),
                                enabled = model != null,
                                onClick = {
                                    showSeamAllowance = !showSeamAllowance
                                    statusText = if (showSeamAllowance) {
                                        "缝份已显示"
                                    } else {
                                        "缝份已隐藏（仍参与计算与另存，仅不显示）"
                                    }
                                }
                            )

                            // 文字显示开关：移到"缝份显"下面，始终可见（原在文字专用工具栏）
                            FloatingToolButton(
                                label = if (showTexts) "字显" else "字隐",
                                active = showTexts,
                                activeColor = Color(0xFF16A34A),
                                onClick = {
                                    showTexts = !showTexts
                                    statusText = if (showTexts) "文字显示已开" else "文字显示已关"
                                }
                            )

                            // 网状图开关：全码文件下，字隐下面显示（关闭=只显示基准码，打开=按筛选叠加多码）
                            if (model != null && (model?.gradedGroups?.isNotEmpty() == true)) {
                                val meshFilterLabel = when (meshSizeMode) {
                                    1 -> "最小/基准/最大"
                                    else -> "全部码"
                                }
                                FloatingToolButton(
                                    label = if (showGradedMesh) "网状图:$meshFilterLabel" else "网状图隐",
                                    active = showGradedMesh,
                                    activeColor = Color(0xFF8B5CF6),
                                    onClick = {
                                        if (!showGradedMesh) {
                                            showGradedMesh = true
                                            meshSizeMode = 0
                                            statusText = "网状图已开：显示全部尺码；再点切换 最小/基准/最大码 同屏"
                                        } else if (meshSizeMode == 0) {
                                            meshSizeMode = 1
                                            statusText = "网状图：最小码、基准码、最大码 同屏显示" +
                                                if (meshScopeSelectedOnly) "（仅选中裁片）" else "（全部裁片）"
                                        } else {
                                            showGradedMesh = false
                                            meshSizeMode = 0
                                            statusText = "网状图已关：只显示基准码裁片"
                                        }
                                    }
                                )
                                FloatingToolButton(
                                    label = if (meshScopeSelectedOnly) "范围:选中裁片" else "范围:全部裁片",
                                    active = meshScopeSelectedOnly,
                                    activeColor = Color(0xFF8B5CF6),
                                    enabled = showGradedMesh,
                                    onClick = {
                                        meshScopeSelectedOnly = !meshScopeSelectedOnly
                                        statusText = if (meshScopeSelectedOnly) {
                                            "网状图范围：仅选中的裁片（先用选裁片点选）"
                                        } else {
                                            "网状图范围：全部裁片"
                                        }
                                    }
                                )

                                // 放码工具入口：字隐下面，点击展开右侧放码面板
                                FloatingToolButton(
                                    label = if (showGradePanel) "放码收起" else "放码",
                                    active = showGradePanel,
                                    activeColor = Color(0xFFF59E0B),
                                    onClick = {
                                        showGradePanel = !showGradePanel
                                        if (!showGradePanel) {
                                            gradePointMode = false
                                            gradeLineMode = false
                                        }
                                        statusText = if (showGradePanel) "放码工具已展开（右侧选择点放码/线放码）" else "放码工具已收起"
                                    }
                                )
                            }
                        }

                        // 右侧上下文子工具栏
                        if (activeTool == CanvasTool.PIECE_TOOL) {
                            Column(
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .padding(end = 8.dp)
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                horizontalAlignment = Alignment.End
                            ) {
                                val hasPieceSelected = selectedId >= 0 || lockedPieceGroupIds.isNotEmpty()
                                val hasFinishedAction = undoStack.isNotEmpty()
                                FloatingToolButton(
                                    label = "归位",
                                    active = false,
                                    activeColor = Color(0xFFF97316),
                                    enabled = model != null,
                                    onClick = { restorePiecesToInitialHome() }
                                )
                                FloatingToolButton(
                                    label = "完成",
                                    active = hasFinishedAction,
                                    activeColor = Color(0xFF16A34A),
                                    enabled = hasPieceSelected || hasFinishedAction,
                                    onClick = {
                                        if (alignPickMode || alignPts.isNotEmpty()) {
                                            alignPickMode = false
                                            alignPts = emptyList()
                                            statusText = "已退出定位选点"
                                        } else if (pointToPointPts.isNotEmpty()) {
                                            pointToPointPts = emptyList()
                                            statusText = "已取消点平移选点"
                                        } else if (hasPieceSelected) {
                                            selectedId = -1
                                            selectedOuterPieceIds = emptySet()
                                            lockedPieceGroupIds = emptySet()
                                            transformPivot = null
                                            activePieceSubMode = PieceToolSubMode.SELECT_PIECE
                                            statusText = "已完成裁片操作并取消选中"
                                        } else {
                                            statusText = "当前操作已完成"
                                        }
                                    }
                                )

                                PieceToolSubMode.entries.filter { sub ->
                                    // 矩形/圆/多边形收纳进「创样片」子菜单，不在主列表平铺
                                    sub != PieceToolSubMode.PIECE_RECTANGLE &&
                                        sub != PieceToolSubMode.PIECE_CIRCLE &&
                                        sub != PieceToolSubMode.PIECE_POLYGON
                                }.forEach { sub ->
                                    FloatingToolButton(
                                        label = sub.label,
                                        active = activePieceSubMode == sub,
                                        activeColor = Color(0xFF0284C7),
                                        onClick = {
                                            activePieceSubMode = sub
                                            when (sub) {
                                                PieceToolSubMode.SELECT_PIECE -> {
                                                    alignPickMode = false
                                                    alignPts = emptyList()
                                                    pointToPointPts = emptyList()
                                                    statusText = "选裁片：第一次点选择，第二次点取消选择，可多选"
                                                }
                                                PieceToolSubMode.ROTATE_PIECE -> {
                                                    alignPickMode = false
                                                    alignPts = emptyList()
                                                    pointToPointPts = emptyList()
                                                    if (selectedId >= 0 || lockedPieceGroupIds.isNotEmpty()) {
                                                        val grp = if (lockedPieceGroupIds.isNotEmpty()) lockedPieceGroupIds else setOf(selectedId)
                                                        val curM = model
                                                        if (curM != null && transformPivot == null) {
                                                            transformPivot = computeGroupAnchor(curM.entities, grp)
                                                        }
                                                        statusText = "旋转：点选中心(可吸附端点)，单指拖动旋转或双击选角度"
                                                    } else {
                                                        statusText = "请先选裁片再旋转"
                                                    }
                                                }
                                                PieceToolSubMode.FLIP_PIECE -> {
                                                    alignPickMode = false
                                                    alignPts = emptyList()
                                                    pointToPointPts = emptyList()
                                                    if (selectedId >= 0 || lockedPieceGroupIds.isNotEmpty()) {
                                                        showPieceFlipDialog = true
                                                    } else {
                                                        statusText = "请先选裁片再翻转"
                                                    }
                                                }
                                                PieceToolSubMode.POINT_TO_POINT -> {
                                                    alignPickMode = false
                                                    alignPts = emptyList()
                                                    pointToPointPts = emptyList()
                                                    statusText = if (selectedId >= 0 || lockedPieceGroupIds.isNotEmpty()) {
                                                        "点平移：依次点选起始点与目标点（可吸附端点）"
                                                    } else {
                                                        "请先选裁片再使用点平移"
                                                    }
                                                }
                                                PieceToolSubMode.ALIGN_PIECE -> {
                                                    pointToPointPts = emptyList()
                                                    if (selectedId >= 0 || lockedPieceGroupIds.isNotEmpty()) {
                                                        alignPickMode = true
                                                        alignPts = emptyList()
                                                        statusText = "定位 [1/4]：请点选本裁片第 1 点"
                                                    } else {
                                                        statusText = "请先选裁片再定位"
                                                    }
                                                }
                                                PieceToolSubMode.PIECE_RECTANGLE,
                                                PieceToolSubMode.PIECE_CIRCLE,
                                                PieceToolSubMode.PIECE_POLYGON -> {
                                                    alignPickMode = false
                                                    alignPts = emptyList()
                                                    pointToPointPts = emptyList()
                                                    statusText = "新建裁片-${sub.label}：空白处单指拖画，或双指/双击输尺寸"
                                                }
                                                PieceToolSubMode.SEAM_ALLOWANCE -> {
                                                    alignPickMode = false
                                                    alignPts = emptyList()
                                                    pointToPointPts = emptyList()
                                                    val wDisplay = seamAllowanceMm / currentUnit.mmFactor
                                                    statusText = String.format(
                                                        Locale.US,
                                                        "缝份(%.1f%s)：点裁片的边=只改那条边(单边)，点裁片内部=四周缝，双击改宽度，负数向内缩",
                                                        wDisplay,
                                                        currentUnit.label
                                                    )
                                                }
                                                PieceToolSubMode.SEAM_SWAP -> {
                                                    // 动作型按钮：立即交换实线与缝份虚线，不进入持续模式
                                                    alignPickMode = false
                                                    alignPts = emptyList()
                                                    pointToPointPts = emptyList()
                                                    activePieceSubMode = PieceToolSubMode.SEAM_ALLOWANCE
                                                    swapSeamWithOutlineForTargets()
                                                }
                                            }
                                        }
                                    )
                                }

                                // [创样片] 收纳矩形/圆/多边形
                                FloatingToolButton(
                                    label = "创样片",
                                    active = showCreatePieceMenu ||
                                        activePieceSubMode == PieceToolSubMode.PIECE_RECTANGLE ||
                                        activePieceSubMode == PieceToolSubMode.PIECE_CIRCLE ||
                                        activePieceSubMode == PieceToolSubMode.PIECE_POLYGON,
                                    activeColor = Color(0xFF0D9488),
                                    enabled = true,
                                    onClick = { showCreatePieceMenu = !showCreatePieceMenu }
                                )
                                if (showCreatePieceMenu) {
                                    Column(
                                        horizontalAlignment = Alignment.End,
                                        verticalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        listOf(
                                            PieceToolSubMode.PIECE_RECTANGLE,
                                            PieceToolSubMode.PIECE_CIRCLE,
                                            PieceToolSubMode.PIECE_POLYGON
                                        ).forEach { sub ->
                                            FloatingToolButton(
                                                label = sub.label,
                                                active = activePieceSubMode == sub,
                                                activeColor = Color(0xFF0284C7),
                                                onClick = {
                                                    activePieceSubMode = sub
                                                    showCreatePieceMenu = false
                                                    alignPickMode = false
                                                    alignPts = emptyList()
                                                    pointToPointPts = emptyList()
                                                    statusText = "新建裁片-${sub.label}：空白处单指拖画，或双指/双击输尺寸"
                                                }
                                            )
                                        }
                                    }
                                }

                                FloatingToolButton(
                                    label = "对称片",
                                    active = symStage > 0,
                                    activeColor = Color(0xFF06B6D4),
                                    enabled = model != null,
                                    onClick = {
                                        if (symStage > 0) {
                                            resetSymPick()
                                            statusText = "对称片：已取消"
                                        } else {
                                            symStage = 1
                                            symPieceIds = emptySet()
                                            symAxisStart = null
                                            symAxisEnd = null
                                            statusText = "对称片 [1/2]：请点选要对称的样片（半片）"
                                        }
                                    }
                                )

                                FloatingToolButton(
                                    label = "线分割",
                                    active = showLineSplitDialog,
                                    activeColor = Color(0xFF7C3AED),
                                    enabled = model != null,
                                    onClick = {
                                        // 两阶段点选：先点选要切开的裁片（自动选中），再点一条切割线，随后弹窗确认。
                                        splitStage = 1
                                        splitCutEntId = null
                                        activePieceSubMode = PieceToolSubMode.SELECT_PIECE
                                        statusText = "线分割 [1/2]：请点选要切开的裁片（点一下即自动选中）"
                                    }
                                )

                                FloatingToolButton(
                                    label = "复制裁片",
                                    active = false,
                                    activeColor = Color(0xFF0891B2),
                                    enabled = selectedId >= 0 || selectedOuterPieceIds.isNotEmpty() || lockedPieceGroupIds.isNotEmpty(),
                                    onClick = {
                                        copyDialogMode = "PIECE"
                                        val span = max(model?.let { it.maxX - it.minX } ?: 10f, model?.let { it.maxY - it.minY } ?: 10f)
                                        val def = max(span * 0.05f, 0.8f)
                                        copyDxInput = String.format(Locale.ROOT, "%.1f", def)
                                        copyDyInput = String.format(Locale.ROOT, "%.1f", -def)
                                        copyCountInput = "1"
                                        showCopyDialog = true
                                    }
                                )

                                FloatingToolButton(
                                    label = "删裁片",
                                    active = false,
                                    activeColor = Color(0xFFDC2626),
                                    enabled = selectedId >= 0 || lockedPieceGroupIds.isNotEmpty(),
                                    onClick = { deleteSelectedPieces() }
                                )
                            }
                        } else if (activeTool == CanvasTool.POINT_LINE_TOOL) {
                            Column(
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .padding(end = 8.dp)
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                horizontalAlignment = Alignment.End
                            ) {
                                val hasPendingDrawOrSelect = drawPoints.isNotEmpty() || selectedId >= 0
                                FloatingToolButton(
                                    label = "完成",
                                    active = hasPendingDrawOrSelect,
                                    activeColor = Color(0xFF16A34A),
                                    enabled = hasPendingDrawOrSelect,
                                    onClick = {
                                        if (drawPoints.isNotEmpty()) {
                                            finishCurrentDrawing()
                                        } else if (selectedId >= 0) {
                                            selectedId = -1
                                            selectedControlIdx = null
                                            selectedPointIndices = emptySet()
                                            activeLineSubMode = LineToolSubMode.SELECT_LINE
                                            statusText = "已取消线选择"
                                        }
                                    }
                                )

                                LineToolSubMode.entries.forEach { sub ->
                                    val isDivideBtn = sub == LineToolSubMode.DIVIDE
                                    FloatingToolButton(
                                        label = if (isDivideBtn) {
                                            if (divideSubMode == DivideSubMode.TWO_POINTS) "等分:两点" else "等分:线上"
                                        } else sub.label,
                                        active = activeLineSubMode == sub,
                                        activeColor = if (isDivideBtn && divideSubMode == DivideSubMode.TWO_POINTS) Color(0xFFEA580C) else Color(0xFF0284C7),
                                        onClick = {
                                            if (isDivideBtn) {
                                                // 默认点线等分；再次点击本按钮在“线上/两点”间切换
                                                divideSubMode = if (activeLineSubMode == LineToolSubMode.DIVIDE) {
                                                    if (divideSubMode == DivideSubMode.ON_LINE) DivideSubMode.TWO_POINTS else DivideSubMode.ON_LINE
                                                } else {
                                                    DivideSubMode.ON_LINE
                                                }
                                                divideTwoPtStart = null
                                                pendingDivideTwoPtEnd = null
                                            }
                                            activeLineSubMode = sub
                                            if (sub == LineToolSubMode.POLYLINE) {
                                                drawPoints = emptyList()
                                                pendingPolylineStartA = null
                                                pendingPolylineStartB = null
                                                pendingPolylineDist = null
                                                statusText = "折线：单击画点，第2点弹窗输尺寸，点“完成”生成"
                                            } else {
                                                drawPoints = emptyList()
                                                pendingPolylineStartA = null
                                                pendingPolylineStartB = null
                                                pendingPolylineDist = null
                                                when (sub) {
                                                    LineToolSubMode.SELECT_LINE -> statusText = "选择线：点选线条，拖控制点，双击控点变弧点，双击空白设点数"
                                                    LineToolSubMode.MOVE_LINE -> statusText = "移线：点选线或曲线，单指拖移（裁片轮廓不可移）"
                                                    LineToolSubMode.CIRCLE -> statusText = "圆：裁片内拖画或双指/双击输半径"
                                                    LineToolSubMode.RECTANGLE -> statusText = "矩形：裁片内拖画或双指/双击输长宽"
                                                    LineToolSubMode.POLYGON -> statusText = "多边形：裁片内拖画或双指/双击输边数与半径/周长"
                                                    LineToolSubMode.DIVIDE -> {
                                                        divideTwoPtStart = null
                                                        pendingDivideTwoPtEnd = null
                                                        statusText = if (divideSubMode == DivideSubMode.TWO_POINTS) {
                                                            "等分(两点)：请依次点选第 1 点与第 2 点；再点“等分:两点”切回线上"
                                                        } else {
                                                            "等分(线上)：请点选需要等分的线；再点“等分:线上”切到两点"
                                                        }
                                                    }
                                                    LineToolSubMode.MOVE_POINTS -> {
                                                        selectedPointIndices = emptySet()
                                                        statusText = "移动点：点选控制点（可多选），单指拖移或双击输距离/XY"
                                                    }
                                                    LineToolSubMode.ADD_BY_TAP -> {
                                                        pendingAddPointDist = null
                                                        pendingAddPointEndpoint = null
                                                        statusText = "增加点：单击线条加点，或双击输入距离"
                                                    }
                                                    LineToolSubMode.REMOVE_BY_TAP -> {
                                                        statusText = "删除点：单击控制点即可删除"
                                                    }
                                                    else -> Unit
                                                }
                                            }
                                        }
                                    )
                                }


                                FloatingToolButton(
                                    label = "复制线",
                                    active = false,
                                    activeColor = Color(0xFF0891B2),
                                    enabled = selectedId >= 0,
                                    onClick = {
                                        copyDialogMode = "LINE"
                                        val span = max(model?.let { it.maxX - it.minX } ?: 10f, model?.let { it.maxY - it.minY } ?: 10f)
                                        val def = max(span * 0.04f, 0.6f)
                                        copyDxInput = String.format(Locale.ROOT, "%.1f", def)
                                        copyDyInput = String.format(Locale.ROOT, "%.1f", -def)
                                        copyCountInput = "1"
                                        showCopyDialog = true
                                    }
                                )

                                FloatingToolButton(
                                    label = "删线",
                                    active = false,
                                    activeColor = Color(0xFFDC2626),
                                    enabled = selectedId >= 0,
                                    onClick = { deleteSelectedEditedLine() }
                                )
                            }
                        } else if (activeTool == CanvasTool.MEASURE) {
                            Column(
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .padding(end = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp),
                                horizontalAlignment = Alignment.End
                            ) {
                                FloatingToolButton(
                                    label = "两点",
                                    active = measureSubMode == MeasureSubMode.TWO_POINTS,
                                    activeColor = Color(0xFF0284C7),
                                    onClick = {
                                        measureSubMode = MeasureSubMode.TWO_POINTS
                                        measureStart = null
                                        measureEnd = null
                                        statusText = "两点测距：依次点选两个位置"
                                    }
                                )
                                FloatingToolButton(
                                    label = "线长",
                                    active = measureSubMode == MeasureSubMode.LINE,
                                    activeColor = Color(0xFF0284C7),
                                    onClick = {
                                        measureSubMode = MeasureSubMode.LINE
                                        statusText = "测线长：点选直线、折线、圆弧或封闭轮廓"
                                    }
                                )
                                FloatingToolButton(
                                    label = "面积",
                                    active = measureSubMode == MeasureSubMode.AREA,
                                    activeColor = Color(0xFF0284C7),
                                    onClick = {
                                        measureSubMode = MeasureSubMode.AREA
                                        statusText = "测面积：点选封闭裁片或封闭区域"
                                    }
                                )
                                FloatingToolButton(
                                    label = if (showMeasuredLabels) "显关" else "显开",
                                    active = showMeasuredLabels,
                                    activeColor = Color(0xFF16A34A),
                                    onClick = {
                                        showMeasuredLabels = !showMeasuredLabels
                                        statusText = if (showMeasuredLabels) "已显示测量标注" else "已隐藏测量标注"
                                    }
                                )
                                FloatingToolButton(
                                    label = "清除",
                                    active = false,
                                    activeColor = Color(0xFFDC2626),
                                    onClick = {
                                        measureStart = null
                                        measureEnd = null
                                        measuredSegments = emptyList()
                                        measuredAreas = emptyList()
                                        dividedMarkers = emptyList()
                                        divideTwoPtStart = null
                                        pendingDivideTwoPtEnd = null
                                        statusText = "已清除测量与等分标注"
                                    }
                                )
                            }
                        }
                        // 右侧文字专用工具（输入字/编辑字/字样式/删字）已移除：
                        // 文字统一走"文字工具点裁片输入 + 双击文字弹窗编辑/移动/复制/删除"。
                        // 文字显示开关"字显"已移到左侧工具栏"缝份显"下面。

                        // 右侧放码面板：点放码 / 线放码
                        // 面板放在主工具栏左侧（主按钮宽 58dp + 边距 8dp + 间隔 8dp = 74dp），避免两列重叠
                        if (showGradePanel && (model?.gradedGroups?.isNotEmpty() == true)) {
                            Column(
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .padding(end = 74.dp)
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(5.dp),
                                horizontalAlignment = Alignment.End
                            ) {
                                FloatingToolButton(
                                    label = if (gradePointMode) "点放码●" else "点放码",
                                    active = gradePointMode,
                                    activeColor = Color(0xFFF59E0B),
                                    onClick = {
                                        gradePointMode = !gradePointMode
                                        if (gradePointMode) gradeLineMode = false
                                        statusText = if (gradePointMode) {
                                            "点放码：点选基准码裁片上的控制点，输入各码 X/Y 档差"
                                        } else {
                                            "点放码已退出"
                                        }
                                    }
                                )
                                FloatingToolButton(
                                    label = if (gradeLineMode) "线放码●" else "线放码",
                                    active = gradeLineMode,
                                    activeColor = Color(0xFFF59E0B),
                                    onClick = {
                                        gradeLineMode = !gradeLineMode
                                        if (gradeLineMode) gradePointMode = false
                                        statusText = if (gradeLineMode) {
                                            "线放码：点选基准码裁片的边，输入各码垂直放码量"
                                        } else {
                                            "线放码已退出"
                                        }
                                    }
                                )
                            }
                        }

                        // 底部状态工具栏
                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            BottomActionChip(
                                label = if (showPieceColorFill) "填色开" else "填色关",
                                active = showPieceColorFill,
                                activeColor = Color(0xFF2563EB),
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    showPieceColorFill = !showPieceColorFill
                                    statusText = if (showPieceColorFill) {
                                        "裁片填色开（透明度 ${(pieceFillAlpha * 100).toInt()}%）"
                                    } else {
                                        "裁片填色关"
                                    }
                                },
                                onDoubleClick = { showFillAlphaDialog = true }
                            )

                            BottomActionChip(
                                label = if (shadowToggleEnabled) "影子开" else "影子关",
                                active = shadowToggleEnabled,
                                activeColor = Color(0xFF7C3AED),
                                modifier = Modifier.weight(1f),
                                onClick = { toggleGlobalShadowDisplay() }
                            )

                            BottomActionChip(
                                label = if (showEndpoints) "端点" else "无端点",
                                active = showEndpoints,
                                activeColor = Color(0xFFEA580C),
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    showEndpoints = !showEndpoints
                                    statusText = if (showEndpoints) "端点显示已开" else "端点显示已关"
                                }
                            )

                            BottomActionChip(
                                label = if (snapEnabled) "吸附:$snapRadiusValue" else "吸附关",
                                active = snapEnabled,
                                activeColor = Color(0xFF059669),
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    snapEnabled = !snapEnabled
                                    statusText = if (snapEnabled) "吸附已开 (半径 $snapRadiusValue)，双击改吸附值" else "吸附已关"
                                },
                                onDoubleClick = { showSnapDialog = true }
                            )

                            BottomActionChip(
                                label = "撤销",
                                active = false,
                                activeColor = Color(0xFF0284C7),
                                enabled = undoStack.isNotEmpty(),
                                modifier = Modifier.weight(1f),
                                onClick = { performUndo() }
                            )

                            BottomActionChip(
                                label = "恢复",
                                active = false,
                                activeColor = Color(0xFF0284C7),
                                enabled = redoStack.isNotEmpty(),
                                modifier = Modifier.weight(1f),
                                onClick = { performRedo() }
                            )
                        }
                    }
                }
            }
        }
    }
}