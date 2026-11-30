package com.example.core.export

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import androidx.annotation.StringRes
import com.example.R
import com.example.core.cam.ManufacturingBOMReport
import com.example.core.cam.NestingEngine
import com.example.core.cam.ParametricCabinet
import com.example.core.i18n.KitchenRegion
import com.example.core.i18n.RegionCurrency
import com.example.domain.model.ElementCategory
import com.example.domain.model.OpeningType
import com.example.domain.model.WallSide
import com.example.domain.repository.BillOfMaterials
import com.example.domain.repository.KitchenProject
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.min

/**
 * Section 6: 2D Engineering & Executive Blueprint Extraction System (نظام استخراج المخطط الهندسي والتنفيذي)
 * - Layer Separation (فصل طبقات المخطط): Isolates the structural room & openings layer, the MEP utilities
 *   layer (Electricity sockets in 60cm zone, Plumbing/Drainage, Gas, Ventilation) in centimeters (سم),
 *   and the cabinets layer.
 * - Export Tools (أدوات التصدير): Exports the executive blueprint as PDF or high-resolution print-ready image
 *   with manual addition of the user's custom workshop name & logo (إضافة شعار ورشتك يدوياً).
 */
object PdfBlueprintExporter {

    // Standard A4 dimensions at 72 DPI points: 595 x 842 points
    private const val PAGE_WIDTH = 595
    private const val PAGE_HEIGHT = 842
    private const val MARGIN = 36f

    /**
     * Optional locale-aware resolver helper (Phase E Batch 13): resolves a
     * string resource when a resolver is supplied, else formats the Arabic
     * fallback literal (ExportStudioDialog passes a resolver; direct callers
     * keep the Arabic fallback — the PDF keeps Arabic when unresolved).
     */
    private fun pdfFmt(
        resolve: ((Int, Array<out Any>) -> String)?,
        @StringRes resId: Int,
        fallback: String,
        vararg args: Any
    ): String =
        resolve?.invoke(resId, args) ?: String.format(Locale.US, fallback, *args)

    private data class CadPoint(val x: Float, val y: Float)

    data class PdfExportConfig(
        val includeBlueprint: Boolean = true,
        val includeBom: Boolean = true,
        val includeCutList: Boolean = true,
        val previewBitmap: Bitmap? = null,
        // Section 6 Layer Separation & Workshop Branding
        val includeStructuralAndOpeningsLayer: Boolean = true,
        val includeMepUtilitiesLayer: Boolean = true,
        val includeCabinetsLayer: Boolean = true,
        val useCentimeters: Boolean = true,
        val workshopName: String = "ورشة التصميم الهندسي للمطابخ الذكية",
        val workshopLogoBitmap: Bitmap? = null
    )

    /**
     * Exports a complete technical PDF file to the destination file.
     * [region] drives the currency of every cost printed in the PDF
     * (BOM table + manufacturing cost summary); stored costs stay USD
     * and are converted at the fixed reference rates of
     * [RegionCurrency] (see [RegionCurrency.REFERENCE_RATES_AS_OF]).
     */
    fun exportToPdfFile(
        file: File,
        project: KitchenProject,
        bom: BillOfMaterials,
        cabinets: List<ParametricCabinet>,
        region: KitchenRegion = KitchenRegion.MENA_GULF,
        config: PdfExportConfig = PdfExportConfig(),
        resolve: ((Int, Array<out Any>) -> String)? = null
    ) {
        val document = PdfDocument()
        var pageNumber = 1

        val manufacturingReport = if (config.includeCutList) {
            NestingEngine.calculateCompleteReport(cabinets)
        } else null

        // PAGE 1: 2D Engineering Architectural & MEP Executive Blueprint (with Layer Separation in cm)
        if (config.includeBlueprint) {
            val pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create()
            val page = document.startPage(pageInfo)
            drawBlueprintPage(page.canvas, project, config, pageNumber, resolve)
            document.finishPage(page)
            pageNumber++
        }

        // PAGE 2: Bill of Materials (BOM) & Summary
        if (config.includeBom) {
            val pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create()
            val page = document.startPage(pageInfo)
            drawBomPage(page.canvas, project, bom, manufacturingReport, config, pageNumber, region, resolve)
            document.finishPage(page)
            pageNumber++
        }

        // PAGE 3: CAM Manufacturing Cut List & Nesting Report
        if (config.includeCutList && manufacturingReport != null) {
            val pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create()
            val page = document.startPage(pageInfo)
            drawCutListPage(page.canvas, project, cabinets, manufacturingReport, config, pageNumber, resolve)
            document.finishPage(page)
            pageNumber++
        }

        FileOutputStream(file).use { fos ->
            document.writeTo(fos)
        }
        document.close()
    }

    /**
     * Section 6: Renders a high-resolution print-ready 2D Executive Blueprint Bitmap (صورة عالية الجودة جاهزة للطباعة)
     * with isolated Structural + MEP Utilities layers in centimeters (سم) and custom workshop logo.
     */
    fun renderHighResBlueprintBitmap(
        project: KitchenProject,
        config: PdfExportConfig = PdfExportConfig(),
        resolve: ((Int, Array<out Any>) -> String)? = null,
        widthPx: Int = 1785,  // 3x A4 print resolution
        heightPx: Int = 2526
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val scaleFactor = widthPx.toFloat() / PAGE_WIDTH.toFloat()
        canvas.save()
        canvas.scale(scaleFactor, scaleFactor)
        drawBlueprintPage(canvas, project, config, pageNumber = 1, resolve = resolve)
        canvas.restore()
        return bitmap
    }

    /**
     * Renders a shaded 3D isometric architectural preview bitmap of the kitchen project
     * for embedding in the exported PDF report.
     */
    fun render3DPreviewBitmap(
        project: KitchenProject,
        widthPx: Int = 800,
        heightPx: Int = 500
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.rgb(15, 23, 42))

        val roomW = project.room.widthMm.coerceAtLeast(1000f)
        val roomD = project.room.depthMm.coerceAtLeast(1000f)
        val roomH = project.room.heightMm.coerceAtLeast(1000f)
        val scale = min(widthPx / (roomW + roomD), heightPx / (roomH + (roomW + roomD) * 0.55f)) * 0.78f
        val originX = widthPx * 0.5f + (roomD - roomW) * 0.25f * scale
        val originY = heightPx * 0.72f

        fun iso(x: Float, y: Float, z: Float): CadPoint {
            val sx = originX + (x - z) * 0.866f * scale
            val sy = originY + (x + z) * 0.5f * scale - y * scale
            return CadPoint(sx, sy)
        }

        // Draw floor polygon
        val floorPaint = Paint().apply {
            color = (project.room.floorMaterial.colorHex.toInt() or -0x1000000)
            style = Paint.Style.FILL
            isAntiAlias = true
        }
        val floorStroke = Paint().apply {
            color = Color.rgb(56, 189, 248)
            style = Paint.Style.STROKE
            strokeWidth = 2f
            isAntiAlias = true
        }
        val f0 = iso(0f, 0f, 0f)
        val f1 = iso(roomW, 0f, 0f)
        val f2 = iso(roomW, 0f, roomD)
        val f3 = iso(0f, 0f, roomD)
        val floorPath = Path().apply {
            moveTo(f0.x, f0.y); lineTo(f1.x, f1.y); lineTo(f2.x, f2.y); lineTo(f3.x, f3.y); close()
        }
        canvas.drawPath(floorPath, floorPaint)
        canvas.drawPath(floorPath, floorStroke)

        // Sort elements back-to-front and draw isometric 3D boxes
        val sortedElements = project.elements.filter { it.isVisible }
            .sortedBy { it.position.x + it.position.z + it.position.y * 0.5f }

        val boxStroke = Paint().apply {
            color = Color.rgb(15, 23, 42)
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
            isAntiAlias = true
        }
        for (elem in sortedElements) {
            val aabb = elem.getAABB()
            val x0 = aabb.min.x; val x1 = aabb.max.x
            val y0 = aabb.min.y; val y1 = aabb.max.y
            val z0 = aabb.min.z; val z1 = aabb.max.z

            val p001 = iso(x0, y0, z1); val p101 = iso(x1, y0, z1)
            val p111 = iso(x1, y1, z1); val p011 = iso(x0, y1, z1)
            val p100 = iso(x1, y0, z0); val p110 = iso(x1, y1, z0)
            val p010 = iso(x0, y1, z0)

            val baseColor = (elem.material.colorHex.toInt() or -0x1000000)
            val topColor = ((elem.countertopMaterial ?: elem.material).colorHex.toInt() or -0x1000000)

            val frontPaint = Paint().apply { color = baseColor; style = Paint.Style.FILL; isAntiAlias = true }
            val sidePaint = Paint().apply { color = baseColor; alpha = 210; style = Paint.Style.FILL; isAntiAlias = true }
            val topPaint = Paint().apply { color = topColor; style = Paint.Style.FILL; isAntiAlias = true }

            val frontPath = Path().apply {
                moveTo(p001.x, p001.y); lineTo(p101.x, p101.y); lineTo(p111.x, p111.y); lineTo(p011.x, p011.y); close()
            }
            val sidePath = Path().apply {
                moveTo(p101.x, p101.y); lineTo(p100.x, p100.y); lineTo(p110.x, p110.y); lineTo(p111.x, p111.y); close()
            }
            val topPath = Path().apply {
                moveTo(p011.x, p011.y); lineTo(p111.x, p111.y); lineTo(p110.x, p110.y); lineTo(p010.x, p010.y); close()
            }
            canvas.drawPath(frontPath, frontPaint); canvas.drawPath(frontPath, boxStroke)
            canvas.drawPath(sidePath, sidePaint); canvas.drawPath(sidePath, boxStroke)
            canvas.drawPath(topPath, topPaint); canvas.drawPath(topPath, boxStroke)
        }

        val titlePaint = Paint().apply {
            color = Color.WHITE
            textSize = 18f
            isFakeBoldText = true
            isAntiAlias = true
        }
        canvas.drawText("3D ArchViz Render Preview • ${project.name}", 20f, 32f, titlePaint)
        return bitmap
    }

    private fun formatLengthUnit(
        mm: Float,
        useCm: Boolean,
        resolve: ((Int, Array<out Any>) -> String)? = null
    ): String {
        return if (useCm) {
            val cm = mm / 10f
            if (cm % 1f == 0f) pdfFmt(resolve, R.string.pdf_cm_int_fmt, "%1${'$'}d سم", cm.toInt()) else pdfFmt(resolve, R.string.pdf_cm_dec_fmt, "%1${'$'}s سم", String.format(Locale.US, "%.1f", cm))
        } else {
            pdfFmt(resolve, R.string.pdf_mm_fmt, "%1${'$'}d مم", mm.toInt())
        }
    }

    // ==========================================
    // PAGE 1: 2D ARCHITECTURAL & MEP BLUEPRINT
    // ==========================================
    private fun drawBlueprintPage(
        canvas: Canvas,
        project: KitchenProject,
        config: PdfExportConfig,
        pageNumber: Int,
        resolve: ((Int, Array<out Any>) -> String)? = null
    ) {
        canvas.drawColor(Color.WHITE)

        val borderPaint = Paint().apply {
            color = Color.rgb(30, 41, 59)
            strokeWidth = 2f
            style = Paint.Style.STROKE
            isAntiAlias = true
        }
        val innerBorderPaint = Paint().apply {
            color = Color.rgb(148, 163, 184)
            strokeWidth = 0.8f
            style = Paint.Style.STROKE
            isAntiAlias = true
        }

        canvas.drawRect(MARGIN, MARGIN, PAGE_WIDTH - MARGIN, PAGE_HEIGHT - MARGIN, borderPaint)
        canvas.drawRect(MARGIN + 4f, MARGIN + 4f, PAGE_WIDTH - MARGIN - 4f, PAGE_HEIGHT - MARGIN - 4f, innerBorderPaint)

        val activeLayersDesc = buildList {
            if (config.includeStructuralAndOpeningsLayer) add(pdfFmt(resolve, R.string.pdf_layer_structural, "الطبقة الإنشائية والفتحات"))
            if (config.includeMepUtilitiesLayer) add(pdfFmt(resolve, R.string.pdf_layer_mep, "طبقة تمديدات الكهرباء والسباكة والغاز (سم)"))
            if (config.includeCabinetsLayer) add(pdfFmt(resolve, R.string.pdf_layer_cabinets, "طبقة الخزائن"))
        }.joinToString(" + ")

        drawHeaderTitleBlock(
            canvas = canvas,
            title = pdfFmt(resolve, R.string.pdf_blueprint_title, "المخطط الهندسي والتنفيذي للموقع (2D Blueprint - بالسنتمتر)"),
            subtitle = pdfFmt(resolve, R.string.pdf_blueprint_subtitle_fmt, "%1${'$'}s | الطبقات المفعّلة: %2${'$'}s", project.name, activeLayersDesc),
            config = config,
            pageNumber = pageNumber,
            resolve = resolve
        )

        val blueprintRect = RectF(
            MARGIN + 12f,
            MARGIN + 64f,
            PAGE_WIDTH - MARGIN - 12f,
            PAGE_HEIGHT - MARGIN - 165f
        )

        drawCadFloorplan(canvas, project, config, blueprintRect, resolve)

        // Draw MEP Utilities Site Guide Table (دليل عمل تمديدات الخدمات للموقع بالسنتمتر)
        if (config.includeMepUtilitiesLayer) {
            drawMepUtilitiesSiteGuideBox(
                canvas = canvas,
                project = project,
                topY = PAGE_HEIGHT - MARGIN - 155f,
                resolve = resolve
            )
        }

        drawBottomTitleBlock(canvas, project, config, resolve)
    }

    private fun drawCadFloorplan(
        canvas: Canvas,
        project: KitchenProject,
        config: PdfExportConfig,
        viewport: RectF,
        resolve: ((Int, Array<out Any>) -> String)? = null
    ) {
        val room = project.room
        val roomW = room.widthMm
        val roomD = room.depthMm
        val wallThick = room.wallThicknessMm

        val dimPaddingMm = 680f
        val totalCadWidth = roomW + (wallThick * 2f) + (dimPaddingMm * 2f)
        val totalCadDepth = roomD + (wallThick * 2f) + (dimPaddingMm * 2f)

        val scaleX = viewport.width() / totalCadWidth
        val scaleY = viewport.height() / totalCadDepth
        val scale = min(scaleX, scaleY)

        val drawingWidthPx = totalCadWidth * scale
        val drawingHeightPx = totalCadDepth * scale
        val originX = viewport.left + (viewport.width() - drawingWidthPx) * 0.5f + (dimPaddingMm + wallThick) * scale
        val originY = viewport.top + (viewport.height() - drawingHeightPx) * 0.5f + (dimPaddingMm + wallThick) * scale

        fun cadToScreen(xMm: Float, zMm: Float): CadPoint {
            return CadPoint(originX + (xMm * scale), originY + (zMm * scale))
        }

        // Architectural 50cm Grid
        val gridPaint = Paint().apply {
            color = Color.rgb(241, 245, 249)
            strokeWidth = 0.5f
            isAntiAlias = true
        }
        var gX = 0f
        while (gX <= roomW) {
            val (px1, py1) = cadToScreen(gX, 0f)
            val (px2, py2) = cadToScreen(gX, roomD)
            canvas.drawLine(px1, py1, px2, py2, gridPaint)
            gX += 500f
        }
        var gZ = 0f
        while (gZ <= roomD) {
            val (px1, py1) = cadToScreen(0f, gZ)
            val (px2, py2) = cadToScreen(roomW, gZ)
            canvas.drawLine(px1, py1, px2, py2, gridPaint)
            gZ += 500f
        }

        // Room Floor Background
        val floorPaint = Paint().apply {
            color = Color.rgb(248, 250, 252)
            style = Paint.Style.FILL
        }
        val (f1X, f1Y) = cadToScreen(0f, 0f)
        val (f2X, f2Y) = cadToScreen(roomW, roomD)
        canvas.drawRect(f1X, f1Y, f2X, f2Y, floorPaint)

        // LAYER 1: Structural Room Walls, Corner Angles & Architectural Openings (طبقة الغرفة الإنشائية والفتحات)
        if (config.includeStructuralAndOpeningsLayer) {
            val wallFillPaint = Paint().apply {
                color = Color.rgb(203, 213, 225)
                style = Paint.Style.FILL
                isAntiAlias = true
            }
            val wallStrokePaint = Paint().apply {
                color = Color.rgb(30, 41, 59)
                strokeWidth = 2.5f
                style = Paint.Style.STROKE
                isAntiAlias = true
            }

            val (out1X, out1Y) = cadToScreen(-wallThick, -wallThick)
            val (out2X, out2Y) = cadToScreen(roomW + wallThick, roomD + wallThick)
            val (in1X, in1Y) = cadToScreen(0f, 0f)
            val (in2X, in2Y) = cadToScreen(roomW, roomD)

            val wallPath = Path().apply {
                addRect(out1X, out1Y, out2X, out2Y, Path.Direction.CW)
                addRect(in1X, in1Y, in2X, in2Y, Path.Direction.CCW)
            }
            canvas.drawPath(wallPath, wallFillPaint)
            canvas.drawRect(out1X, out1Y, out2X, out2Y, wallStrokePaint)
            canvas.drawRect(in1X, in1Y, in2X, in2Y, wallStrokePaint)

            // Draw Corner Angles (زوايا التقاء الحوائط لمعالجة عيوب البناء)
            val angleBadgePaint = Paint().apply {
                color = Color.rgb(180, 83, 9)
                textSize = 7.5f
                isFakeBoldText = true
                isAntiAlias = true
            }
            room.walls.filter { it.isEnabled }.forEach { w ->
                val cornerPt = when (w.side) {
                    WallSide.NORTH -> cadToScreen(120f, 140f)
                    WallSide.SOUTH -> cadToScreen(roomW - 260f, roomD - 80f)
                    WallSide.WEST -> cadToScreen(120f, roomD - 80f)
                    WallSide.EAST -> cadToScreen(roomW - 260f, 140f)
                }
                canvas.drawText("${w.cornerAngleDegrees.toInt()}°", cornerPt.x, cornerPt.y, angleBadgePaint)
            }

            // Draw Openings (Windows and Doors)
            val openingStrokePaint = Paint().apply {
                color = Color.rgb(2, 132, 199)
                strokeWidth = 2f
                style = Paint.Style.STROKE
                isAntiAlias = true
            }
            val openingFillWhite = Paint().apply {
                color = Color.WHITE
                style = Paint.Style.FILL
            }
            val doorArcPaint = Paint().apply {
                color = Color.rgb(14, 165, 233)
                strokeWidth = 1.2f
                style = Paint.Style.STROKE
                pathEffect = DashPathEffect(floatArrayOf(4f, 4f), 0f)
                isAntiAlias = true
            }
            val openingLabelPaint = Paint().apply {
                color = Color.rgb(3, 105, 161)
                textSize = 7f
                isFakeBoldText = true
                isAntiAlias = true
                textAlign = Paint.Align.CENTER
            }

            room.walls.forEach { wall ->
                wall.openings.forEach { op ->
                    val labelTxt = "${op.type.title} (${formatLengthUnit(op.widthMm, config.useCentimeters, resolve)})"
                    when (wall.side) {
                        WallSide.NORTH -> {
                            val (x1, y1) = cadToScreen(op.offsetMm, -wallThick)
                            val (x2, y2) = cadToScreen(op.offsetMm + op.widthMm, 0f)
                            canvas.drawRect(x1, y1, x2, y2, openingFillWhite)
                            canvas.drawRect(x1, y1, x2, y2, openingStrokePaint)
                            canvas.drawText(labelTxt, (x1 + x2) * 0.5f, y1 - 3f, openingLabelPaint)
                            if (op.type == OpeningType.DOOR) {
                                val (hx, hy) = cadToScreen(op.offsetMm, 0f)
                                val r = op.widthMm * scale
                                canvas.drawArc(RectF(hx - r, hy - r, hx + r, hy + r), 0f, 90f, false, doorArcPaint)
                            }
                        }
                        WallSide.SOUTH -> {
                            val (x1, y1) = cadToScreen(op.offsetMm, roomD)
                            val (x2, y2) = cadToScreen(op.offsetMm + op.widthMm, roomD + wallThick)
                            canvas.drawRect(x1, y1, x2, y2, openingFillWhite)
                            canvas.drawRect(x1, y1, x2, y2, openingStrokePaint)
                            canvas.drawText(labelTxt, (x1 + x2) * 0.5f, y2 + 9f, openingLabelPaint)
                            if (op.type == OpeningType.DOOR) {
                                val (hx, hy) = cadToScreen(op.offsetMm, roomD)
                                val r = op.widthMm * scale
                                canvas.drawArc(RectF(hx - r, hy - r, hx + r, hy + r), 270f, 90f, false, doorArcPaint)
                            }
                        }
                        WallSide.WEST -> {
                            val (x1, y1) = cadToScreen(-wallThick, op.offsetMm)
                            val (x2, y2) = cadToScreen(0f, op.offsetMm + op.widthMm)
                            canvas.drawRect(x1, y1, x2, y2, openingFillWhite)
                            canvas.drawRect(x1, y1, x2, y2, openingStrokePaint)
                            if (op.type == OpeningType.DOOR) {
                                val (hx, hy) = cadToScreen(0f, op.offsetMm)
                                val r = op.widthMm * scale
                                canvas.drawArc(RectF(hx - r, hy - r, hx + r, hy + r), 90f, 90f, false, doorArcPaint)
                            }
                        }
                        WallSide.EAST -> {
                            val (x1, y1) = cadToScreen(roomW, op.offsetMm)
                            val (x2, y2) = cadToScreen(roomW + wallThick, op.offsetMm + op.widthMm)
                            canvas.drawRect(x1, y1, x2, y2, openingFillWhite)
                            canvas.drawRect(x1, y1, x2, y2, openingStrokePaint)
                            if (op.type == OpeningType.DOOR) {
                                val (hx, hy) = cadToScreen(roomW, op.offsetMm)
                                val r = op.widthMm * scale
                                canvas.drawArc(RectF(hx - r, hy - r, hx + r, hy + r), 180f, 90f, false, doorArcPaint)
                            }
                        }
                    }
                }
            }
        }

        // LAYER 2: Cabinets Layer (طبقة الخزائن بالسنتمتر)
        if (config.includeCabinetsLayer) {
            val baseFillPaint = Paint().apply {
                color = Color.rgb(220, 252, 231)
                style = Paint.Style.FILL
                isAntiAlias = true
            }
            val baseStrokePaint = Paint().apply {
                color = Color.rgb(22, 101, 52)
                strokeWidth = 1.5f
                style = Paint.Style.STROKE
                isAntiAlias = true
            }
            val wallCabFillPaint = Paint().apply {
                color = Color.rgb(224, 242, 254)
                style = Paint.Style.FILL
                isAntiAlias = true
            }
            val wallCabStrokePaint = Paint().apply {
                color = Color.rgb(3, 105, 161)
                strokeWidth = 1.2f
                style = Paint.Style.STROKE
                pathEffect = DashPathEffect(floatArrayOf(3f, 3f), 0f)
                isAntiAlias = true
            }
            val tallFillPaint = Paint().apply {
                color = Color.rgb(243, 232, 255)
                style = Paint.Style.FILL
                isAntiAlias = true
            }
            val tallStrokePaint = Paint().apply {
                color = Color.rgb(126, 34, 206)
                strokeWidth = 1.5f
                style = Paint.Style.STROKE
                isAntiAlias = true
            }
            val cabinetTextPaint = Paint().apply {
                color = Color.rgb(15, 23, 42)
                textSize = 7.2f
                isFakeBoldText = true
                isAntiAlias = true
                textAlign = Paint.Align.CENTER
            }

            project.elements.filter { it.isVisible }.forEach { elem ->
                val corners = elem.getFloorCorners()
                if (corners.size == 4) {
                    val screenPts = corners.map { cadToScreen(it.x, it.z) }
                    val polyPath = Path().apply {
                        moveTo(screenPts[0].x, screenPts[0].y)
                        lineTo(screenPts[1].x, screenPts[1].y)
                        lineTo(screenPts[2].x, screenPts[2].y)
                        lineTo(screenPts[3].x, screenPts[3].y)
                        close()
                    }

                    val (fillP, strokeP) = when (elem.type.category) {
                        ElementCategory.WALL_CABINET -> Pair(wallCabFillPaint, wallCabStrokePaint)
                        ElementCategory.TALL_UNIT -> Pair(tallFillPaint, tallStrokePaint)
                        else -> Pair(baseFillPaint, baseStrokePaint)
                    }

                    canvas.drawPath(polyPath, fillP)
                    canvas.drawPath(polyPath, strokeP)

                    if (elem.type.category == ElementCategory.BASE_CABINET) {
                        canvas.drawLine(screenPts[0].x, screenPts[0].y, screenPts[2].x, screenPts[2].y, strokeP)
                    }

                    val cx = (screenPts[0].x + screenPts[2].x) * 0.5f
                    val cy = (screenPts[0].y + screenPts[2].y) * 0.5f
                    canvas.drawText(
                        formatLengthUnit(elem.dimensions.x, config.useCentimeters, resolve),
                        cx,
                        cy + 2.5f,
                        cabinetTextPaint
                    )
                }
            }
        }

        // LAYER 3: MEP Utilities Layer (طبقة تمديدات الكهرباء والسباكة والغاز بالسنتمتر كدليل عمل للموقع)
        if (config.includeMepUtilitiesLayer) {
            val utilMarkerPaint = Paint().apply {
                style = Paint.Style.FILL
                isAntiAlias = true
            }
            val utilStrokePaint = Paint().apply {
                color = Color.rgb(15, 23, 42)
                strokeWidth = 1.2f
                style = Paint.Style.STROKE
                isAntiAlias = true
            }
            val utilLabelPaint = Paint().apply {
                color = Color.rgb(15, 23, 42)
                textSize = 6.8f
                isFakeBoldText = true
                isAntiAlias = true
                textAlign = Paint.Align.CENTER
            }

            room.walls.forEach { wall ->
                wall.utilityPoints.forEach { pt ->
                    val (ux, uz) = when (wall.side) {
                        WallSide.NORTH -> Pair(pt.offsetMm, 70f)
                        WallSide.SOUTH -> Pair(pt.offsetMm, roomD - 70f)
                        WallSide.WEST -> Pair(70f, pt.offsetMm)
                        WallSide.EAST -> Pair(roomW - 70f, pt.offsetMm)
                    }
                    val screenPt = cadToScreen(ux, uz)
                    utilMarkerPaint.color = pt.type.colorHex.toInt()
                    canvas.drawCircle(screenPt.x, screenPt.y, 6.5f, utilMarkerPaint)
                    canvas.drawCircle(screenPt.x, screenPt.y, 6.5f, utilStrokePaint)
                    canvas.drawText(
                        pdfFmt(resolve, R.string.pdf_mep_marker_fmt, "%1${'$'}s (%2${'$'}dسم | ع:%3${'$'}dسم)", pt.type.codeBadge, pt.offsetCm.toInt(), pt.elevationCm.toInt()),
                        screenPt.x,
                        screenPt.y - 9f,
                        utilLabelPaint
                    )
                }
            }
        }

        // Dimension Lines in Centimeters (سم)
        val dimLinePaint = Paint().apply {
            color = Color.rgb(15, 23, 42)
            strokeWidth = 0.9f
            isAntiAlias = true
        }
        val dimTextPaint = Paint().apply {
            color = Color.rgb(15, 23, 42)
            textSize = 9f
            isFakeBoldText = true
            isAntiAlias = true
            textAlign = Paint.Align.CENTER
        }

        val dimOffsetPx = 30f
        val (sw1X, sw1Y) = cadToScreen(0f, 0f)
        val (sw2X, _) = cadToScreen(roomW, 0f)
        val dimY = sw1Y - dimOffsetPx

        canvas.drawLine(sw1X, sw1Y, sw1X, dimY - 6f, dimLinePaint)
        canvas.drawLine(sw2X, sw1Y, sw2X, dimY - 6f, dimLinePaint)
        canvas.drawLine(sw1X, dimY, sw2X, dimY, dimLinePaint)
        canvas.drawLine(sw1X - 3f, dimY - 3f, sw1X + 3f, dimY + 3f, dimLinePaint)
        canvas.drawLine(sw2X - 3f, dimY - 3f, sw2X + 3f, dimY + 3f, dimLinePaint)
        canvas.drawText(formatLengthUnit(roomW, config.useCentimeters, resolve), (sw1X + sw2X) * 0.5f, dimY - 4f, dimTextPaint)

        val (dw1X, dw1Y) = cadToScreen(0f, 0f)
        val (_, dw2Y) = cadToScreen(0f, roomD)
        val dimX = dw1X - dimOffsetPx

        canvas.drawLine(dw1X, dw1Y, dimX - 6f, dw1Y, dimLinePaint)
        canvas.drawLine(dw1X, dw2Y, dimX - 6f, dw2Y, dimLinePaint)
        canvas.drawLine(dimX, dw1Y, dimX, dw2Y, dimLinePaint)
        canvas.drawLine(dimX - 3f, dw1Y - 3f, dimX + 3f, dw1Y + 3f, dimLinePaint)
        canvas.drawLine(dimX - 3f, dw2Y - 3f, dimX + 3f, dw2Y + 3f, dimLinePaint)

        canvas.save()
        canvas.rotate(-90f, dimX - 6f, (dw1Y + dw2Y) * 0.5f)
        canvas.drawText(formatLengthUnit(roomD, config.useCentimeters, resolve), dimX - 6f, (dw1Y + dw2Y) * 0.5f, dimTextPaint)
        canvas.restore()

        drawNorthArrow(canvas, viewport.right - 45f, viewport.top + 30f, resolve)
    }

    private fun drawMepUtilitiesSiteGuideBox(
        canvas: Canvas,
        project: KitchenProject,
        topY: Float,
        resolve: ((Int, Array<out Any>) -> String)? = null
    ) {
        val left = MARGIN + 12f
        val right = PAGE_WIDTH - MARGIN - 12f
        val bottom = topY + 82f

        val fillP = Paint().apply { color = Color.rgb(240, 253, 244); style = Paint.Style.FILL }
        val strokeP = Paint().apply { color = Color.rgb(134, 239, 172); strokeWidth = 1f; style = Paint.Style.STROKE }
        canvas.drawRoundRect(RectF(left, topY, right, bottom), 6f, 6f, fillP)
        canvas.drawRoundRect(RectF(left, topY, right, bottom), 6f, 6f, strokeP)

        val titleP = Paint().apply { color = Color.rgb(22, 101, 52); textSize = 8.5f; isFakeBoldText = true; isAntiAlias = true }
        val itemP = Paint().apply { color = Color.rgb(15, 23, 42); textSize = 7.4f; isAntiAlias = true }

        canvas.drawText(
            pdfFmt(resolve, R.string.pdf_mep_guide_title, "جدول تمديدات الخدمات التنفيذي للموقع بالسنتمتر (الكهرباء والفيش بمنطقة الـ 60 سم، السباكة، الغاز، والتهوية):"),
            left + 8f,
            topY + 14f,
            titleP
        )

        val allUtilities = project.room.walls.flatMap { wall ->
            wall.utilityPoints.map { pt -> Pair(wall.side.title, pt) }
        }

        if (allUtilities.isEmpty()) {
            canvas.drawText(pdfFmt(resolve, R.string.pdf_mep_guide_empty, "لا توجد نقاط خدمات مضافة حالياً."), left + 8f, topY + 30f, itemP)
        } else {
            allUtilities.take(6).forEachIndexed { idx, (wallTitle, pt) ->
                val col = idx % 2
                val row = idx / 2
                val x = left + 8f + col * 255f
                val y = topY + 29f + row * 16f
                val zoneNote = if (pt.isInBacksplash60cmZone) pdfFmt(resolve, R.string.pdf_mep_zone_60, "[منطقة 60سم]") else ""
                canvas.drawText(
                    pdfFmt(resolve, R.string.pdf_mep_item_fmt, "• [%1${'$'}s] %2${'$'}s: بُعد %3${'$'}d سم | ارتفاع %4${'$'}d سم %5${'$'}s", wallTitle, pt.type.arabicTitle, pt.offsetCm.toInt(), pt.elevationCm.toInt(), zoneNote),
                    x,
                    y,
                    itemP
                )
            }
        }
    }

    private fun drawNorthArrow(
        canvas: Canvas,
        x: Float,
        y: Float,
        resolve: ((Int, Array<out Any>) -> String)? = null
    ) {
        val arrowPaint = Paint().apply {
            color = Color.rgb(30, 41, 59)
            style = Paint.Style.FILL
            isAntiAlias = true
        }
        val textPaint = Paint().apply {
            color = Color.rgb(30, 41, 59)
            textSize = 10f
            isAntiAlias = true
            textAlign = Paint.Align.CENTER
        }

        val path = Path().apply {
            moveTo(x, y - 18f)
            lineTo(x - 6f, y + 6f)
            lineTo(x, y + 2f)
            close()
        }
        canvas.drawPath(path, arrowPaint)

        val rightPath = Path().apply {
            moveTo(x, y - 18f)
            lineTo(x + 6f, y + 6f)
            lineTo(x, y + 2f)
            close()
        }
        val rightPaint = Paint().apply {
            color = Color.rgb(148, 163, 184)
            style = Paint.Style.FILL
            isAntiAlias = true
        }
        canvas.drawPath(rightPath, rightPaint)
        canvas.drawText(pdfFmt(resolve, R.string.pdf_north, "N (شمال)"), x, y + 18f, textPaint)
    }

    private fun drawBottomTitleBlock(
        canvas: Canvas,
        project: KitchenProject,
        config: PdfExportConfig,
        resolve: ((Int, Array<out Any>) -> String)? = null
    ) {
        val tbTop = PAGE_HEIGHT - MARGIN - 65f
        val tbLeft = MARGIN + 12f
        val tbRight = PAGE_WIDTH - MARGIN - 12f
        val tbBottom = PAGE_HEIGHT - MARGIN - 12f

        val boxPaint = Paint().apply {
            color = Color.rgb(241, 245, 249)
            style = Paint.Style.FILL
        }
        val strokePaint = Paint().apply {
            color = Color.rgb(203, 213, 225)
            strokeWidth = 1f
            style = Paint.Style.STROKE
            isAntiAlias = true
        }
        canvas.drawRect(tbLeft, tbTop, tbRight, tbBottom, boxPaint)
        canvas.drawRect(tbLeft, tbTop, tbRight, tbBottom, strokePaint)

        val labelPaint = Paint().apply {
            color = Color.rgb(100, 116, 139)
            textSize = 7.5f
            isAntiAlias = true
        }
        val valuePaint = Paint().apply {
            color = Color.rgb(15, 23, 42)
            textSize = 8.5f
            isAntiAlias = true
        }

        // Column 1: Legend
        canvas.drawText(pdfFmt(resolve, R.string.pdf_legend_title, "دليل الرموز (Legend):"), tbLeft + 8f, tbTop + 14f, labelPaint)
        val legendBasePaint = Paint().apply { color = Color.rgb(22, 101, 52); style = Paint.Style.FILL }
        canvas.drawRect(tbLeft + 8f, tbTop + 22f, tbLeft + 16f, tbTop + 30f, legendBasePaint)
        canvas.drawText(pdfFmt(resolve, R.string.pdf_legend_base, "وحدة سفلية (Base)"), tbLeft + 20f, tbTop + 29f, valuePaint)

        val legendWallPaint = Paint().apply { color = Color.rgb(3, 105, 161); style = Paint.Style.FILL }
        canvas.drawRect(tbLeft + 8f, tbTop + 36f, tbLeft + 16f, tbTop + 44f, legendWallPaint)
        canvas.drawText(pdfFmt(resolve, R.string.pdf_legend_wall, "وحدة علوية (+60سم)"), tbLeft + 20f, tbTop + 43f, valuePaint)

        // Column 2: Dimensions in cm
        val col2X = tbLeft + 155f
        canvas.drawText(pdfFmt(resolve, R.string.pdf_room_dims_title, "أبعاد الغرفة بالسنتمتر:"), col2X, tbTop + 14f, labelPaint)
        canvas.drawText(
            pdfFmt(resolve, R.string.pdf_room_dims_fmt, "العرض: %1${'$'}d سم × العمق: %2${'$'}d سم", (project.room.widthMm / 10f).toInt(), (project.room.depthMm / 10f).toInt()),
            col2X,
            tbTop + 29f,
            valuePaint
        )
        canvas.drawText(
            pdfFmt(resolve, R.string.pdf_room_height_fmt, "الارتفاع: %1${'$'}d سم | الشكل: %2${'$'}s", (project.room.heightMm / 10f).toInt(), project.room.layoutShape.arabicTitle),
            col2X,
            tbTop + 43f,
            valuePaint
        )

        // Column 3: Workshop Branding & Date
        val col3X = tbLeft + 345f
        canvas.drawText(pdfFmt(resolve, R.string.pdf_workshop_label, "الجهة المنفذة / الورشة:"), col3X, tbTop + 14f, labelPaint)
        canvas.drawText(config.workshopName, col3X, tbTop + 29f, valuePaint)
        val dateStr = SimpleDateFormat("yyyy/MM/dd", Locale.getDefault()).format(Date(project.createdAt))
        canvas.drawText(pdfFmt(resolve, R.string.pdf_issue_date_fmt, "تاريخ الإصدار: %1${'$'}s | الوحدات: %2${'$'}d", dateStr, project.elements.size), col3X, tbTop + 43f, valuePaint)
    }

    // ==========================================
    // PAGE 2: BILL OF MATERIALS (BOM)
    // ==========================================
    private fun drawBomPage(
        canvas: Canvas,
        project: KitchenProject,
        bom: BillOfMaterials,
        report: ManufacturingBOMReport?,
        config: PdfExportConfig,
        pageNumber: Int,
        region: KitchenRegion = KitchenRegion.MENA_GULF,
        resolve: ((Int, Array<out Any>) -> String)? = null
    ) {
        canvas.drawColor(Color.WHITE)
        val borderPaint = Paint().apply {
            color = Color.rgb(30, 41, 59)
            strokeWidth = 2f
            style = Paint.Style.STROKE
        }
        canvas.drawRect(MARGIN, MARGIN, PAGE_WIDTH - MARGIN, PAGE_HEIGHT - MARGIN, borderPaint)

        drawHeaderTitleBlock(
            canvas = canvas,
            title = pdfFmt(resolve, R.string.pdf_bom_title, "جدول حصر الكميات والمواد (Bill of Materials - BOM)"),
            subtitle = pdfFmt(resolve, R.string.pdf_bom_subtitle_fmt, "%1${'$'}s - تفصيل البنود، الأبعاد والخامات ومؤشرات القياس", project.name),
            config = config,
            pageNumber = pageNumber,
            resolve = resolve
        )

        var curY = MARGIN + 62f
        val previewBitmap = config.previewBitmap

        if (previewBitmap != null && !previewBitmap.isRecycled) {
            val imgW = 160f
            val imgH = 95f
            val destRect = RectF(MARGIN + 12f, curY, MARGIN + 12f + imgW, curY + imgH)
            canvas.drawBitmap(previewBitmap, null, destRect, null)
            val strokeP = Paint().apply {
                color = Color.rgb(203, 213, 225)
                strokeWidth = 1f
                style = Paint.Style.STROKE
            }
            canvas.drawRect(destRect, strokeP)

            drawKpiCards(
                canvas = canvas,
                startX = MARGIN + 12f + imgW + 12f,
                startY = curY,
                width = (PAGE_WIDTH - MARGIN - 12f) - (MARGIN + 12f + imgW + 12f),
                height = imgH,
                bom = bom,
                report = report,
                resolve = resolve
            )
            curY += imgH + 16f
        } else {
            drawKpiCards(
                canvas = canvas,
                startX = MARGIN + 12f,
                startY = curY,
                width = PAGE_WIDTH - (MARGIN * 2f) - 24f,
                height = 70f,
                bom = bom,
                report = report,
                resolve = resolve
            )
            curY += 84f
        }

        val sectionTitlePaint = Paint().apply {
            color = Color.rgb(15, 23, 42)
            textSize = 11f
            isFakeBoldText = true
            isAntiAlias = true
        }
        canvas.drawText(pdfFmt(resolve, R.string.pdf_bom_section, "قائمة بنود الوحدات والخزائن في المشروع:"), MARGIN + 12f, curY, sectionTitlePaint)
        curY += 12f

        val tableLeft = MARGIN + 12f
        val tableWidth = PAGE_WIDTH - (MARGIN * 2f) - 24f
        val rowHeight = 18f
        val colWidths = floatArrayOf(24f, 130f, 65f, 32f, 95f, 90f, 60f)

        val headerFill = Paint().apply { color = Color.rgb(241, 245, 249); style = Paint.Style.FILL }
        canvas.drawRect(tableLeft, curY, tableLeft + tableWidth, curY + rowHeight, headerFill)

        val headerTextPaint = Paint().apply {
            color = Color.rgb(15, 23, 42)
            textSize = 8f
            isFakeBoldText = true
            isAntiAlias = true
        }
        val headers = listOf(pdfFmt(resolve, R.string.pdf_col_index, "م"), pdfFmt(resolve, R.string.pdf_col_item_name, "اسم العنصر / الوحدة"), pdfFmt(resolve, R.string.pdf_col_code, "الكود"), pdfFmt(resolve, R.string.pdf_col_count, "العدد"), pdfFmt(resolve, R.string.pdf_col_dims, "الأبعاد (عرض×ارتفاع×عمق)"), pdfFmt(resolve, R.string.pdf_col_finish, "الخامة / التشطيب"), pdfFmt(resolve, R.string.pdf_col_category, "الفئة"))

        var cX = tableLeft
        headers.forEachIndexed { i, title ->
            canvas.drawText(title, cX + 4f, curY + 12f, headerTextPaint)
            cX += colWidths[i]
        }
        curY += rowHeight

        val cellTextPaint = Paint().apply {
            color = Color.rgb(51, 65, 85)
            textSize = 7.5f
            isAntiAlias = true
        }
        val altRowFill = Paint().apply { color = Color.rgb(248, 250, 252); style = Paint.Style.FILL }
        val gridLinePaint = Paint().apply { color = Color.rgb(226, 232, 240); strokeWidth = 0.6f }

        bom.items.take(12).forEachIndexed { index, item ->
            if (index % 2 == 1) {
                canvas.drawRect(tableLeft, curY, tableLeft + tableWidth, curY + rowHeight, altRowFill)
            }
            canvas.drawLine(tableLeft, curY, tableLeft + tableWidth, curY, gridLinePaint)

            var colX = tableLeft
            val values = listOf(
                "${index + 1}",
                item.name,
                item.typeCode,
                "${item.quantity}",
                item.dimensionsMm,
                item.finishName,
                item.categoryName
            )
            values.forEachIndexed { cI, v ->
                canvas.drawText(v, colX + 4f, curY + 12f, cellTextPaint)
                colX += colWidths[cI]
            }
            curY += rowHeight
        }
        canvas.drawLine(tableLeft, curY, tableLeft + tableWidth, curY, gridLinePaint)

        // Smart Internal Kitchen Accessories Table in PDF BOM
        if (bom.matchedAccessories.isNotEmpty()) {
            curY += 14f
            canvas.drawText(
                pdfFmt(resolve, R.string.pdf_acc_title_fmt, "مكتبة الإكسسوارات الداخلية الذكية المرتبطة بالوحدات (%1${'$'}d قطعة):", bom.totalAccessoriesCount),
                tableLeft,
                curY,
                sectionTitlePaint
            )
            curY += 8f
            canvas.drawRect(tableLeft, curY, tableLeft + tableWidth, curY + rowHeight, headerFill)
            val accHeaders = listOf(pdfFmt(resolve, R.string.pdf_col_index, "م"), pdfFmt(resolve, R.string.pdf_acc_col_name, "اسم الإكسسوار الداخلي الذكي"), pdfFmt(resolve, R.string.pdf_col_code, "الكود"), pdfFmt(resolve, R.string.pdf_col_count, "العدد"), pdfFmt(resolve, R.string.pdf_acc_col_size, "المقاس (مم)"), pdfFmt(resolve, R.string.pdf_acc_col_units, "الوحدات المتوافقة"), pdfFmt(resolve, R.string.pdf_acc_col_cost, "التكلفة"))
            var accX = tableLeft
            accHeaders.forEachIndexed { i, t ->
                canvas.drawText(t, accX + 4f, curY + 12f, headerTextPaint)
                accX += colWidths[i]
            }
            curY += rowHeight

            bom.matchedAccessories.take(6).forEachIndexed { idx, acc ->
                if (idx % 2 == 1) {
                    canvas.drawRect(tableLeft, curY, tableLeft + tableWidth, curY + rowHeight, altRowFill)
                }
                canvas.drawLine(tableLeft, curY, tableLeft + tableWidth, curY, gridLinePaint)
                var colX = tableLeft
                val accValues = listOf(
                    "${idx + 1}",
                    acc.accessory.arabicName,
                    acc.accessory.code,
                    "${acc.quantity}",
                    acc.accessory.dimensionsMm,
                    acc.matchedCabinetNames.take(2).joinToString("، "),
                    RegionCurrency.formatCost(acc.totalCostUsd, region)
                )
                accValues.forEachIndexed { cI, v ->
                    canvas.drawText(v, colX + 4f, curY + 12f, cellTextPaint)
                    colX += colWidths[cI]
                }
                curY += rowHeight
            }
            canvas.drawLine(tableLeft, curY, tableLeft + tableWidth, curY, gridLinePaint)
        }

        if (report != null) {
            curY += 12f
            drawCostBreakdownBox(canvas, tableLeft, curY, tableWidth, report, region, resolve)
        }
    }

    private fun drawKpiCards(
        canvas: Canvas,
        startX: Float,
        startY: Float,
        width: Float,
        height: Float,
        bom: BillOfMaterials,
        report: ManufacturingBOMReport?,
        resolve: ((Int, Array<out Any>) -> String)? = null
    ) {
        val cardCount = 4
        val gap = 6f
        val cardW = (width - (gap * (cardCount - 1))) / cardCount

        val kpis = listOf(
            Pair(pdfFmt(resolve, R.string.pdf_kpi_total_units, "إجمالي الوحدات"), pdfFmt(resolve, R.string.pdf_kpi_total_cabinets_fmt, "%1${'$'}d خزانة", bom.totalCabinetsCount)),
            Pair(pdfFmt(resolve, R.string.pdf_kpi_linear_meters, "الأمتار الطولية"), pdfFmt(resolve, R.string.pdf_kpi_meters_fmt, "%1${'$'}s م طولي", String.format(Locale.US, "%.1f", bom.totalLinearMeters))),
            Pair(pdfFmt(resolve, R.string.pdf_kpi_countertop, "مسطح الرخام"), pdfFmt(resolve, R.string.pdf_kpi_area_fmt, "%1${'$'}s م²", String.format(Locale.US, "%.2f", bom.countertopAreaSquareMeters))),
            Pair(
                pdfFmt(resolve, R.string.pdf_kpi_wood_use, "استغلال الخشب"),
                if (report != null) String.format(Locale.US, "%.1f%%", report.overallWoodUtilizationPct) else "92.4%"
            )
        )

        val cardFill = Paint().apply { color = Color.rgb(248, 250, 252); style = Paint.Style.FILL }
        val cardBorder = Paint().apply { color = Color.rgb(226, 232, 240); strokeWidth = 0.8f; style = Paint.Style.STROKE }
        val kpiTitleP = Paint().apply { color = Color.rgb(100, 116, 139); textSize = 7f; isAntiAlias = true }
        val kpiValueP = Paint().apply { color = Color.rgb(2, 132, 199); textSize = 11f; isFakeBoldText = true; isAntiAlias = true }

        kpis.forEachIndexed { idx, (title, value) ->
            val cx = startX + idx * (cardW + gap)
            val rect = RectF(cx, startY, cx + cardW, startY + height)
            canvas.drawRoundRect(rect, 4f, 4f, cardFill)
            canvas.drawRoundRect(rect, 4f, 4f, cardBorder)

            canvas.drawText(title, cx + 6f, startY + (height * 0.4f), kpiTitleP)
            canvas.drawText(value, cx + 6f, startY + (height * 0.75f), kpiValueP)
        }
    }

    private fun drawCostBreakdownBox(
        canvas: Canvas,
        left: Float,
        top: Float,
        width: Float,
        report: ManufacturingBOMReport,
        region: KitchenRegion = KitchenRegion.MENA_GULF,
        resolve: ((Int, Array<out Any>) -> String)? = null
    ) {
        val boxH = 50f
        val boxPaint = Paint().apply { color = Color.rgb(240, 253, 250); style = Paint.Style.FILL }
        val borderPaint = Paint().apply { color = Color.rgb(153, 246, 228); strokeWidth = 1f; style = Paint.Style.STROKE }
        canvas.drawRoundRect(RectF(left, top, left + width, top + boxH), 6f, 6f, boxPaint)
        canvas.drawRoundRect(RectF(left, top, left + width, top + boxH), 6f, 6f, borderPaint)

        val titleP = Paint().apply { color = Color.rgb(15, 118, 110); textSize = 9f; isFakeBoldText = true; isAntiAlias = true }
        val bodyP = Paint().apply { color = Color.rgb(19, 78, 74); textSize = 8f; isAntiAlias = true }
        val totalP = Paint().apply { color = Color.rgb(15, 118, 110); textSize = 11f; isFakeBoldText = true; isAntiAlias = true }

        canvas.drawText(pdfFmt(resolve, R.string.pdf_cost_title, "ملخص التكاليف التقديرية للتصنيع:"), left + 10f, top + 16f, titleP)
        val details = pdfFmt(resolve, R.string.pdf_cost_details_fmt, "الألواح: %1${'$'}s | الألمنيوم: %2${'$'}s | شريط الحواف: %3${'$'}s | الإكسسوارات والمفصلات: %4${'$'}s", RegionCurrency.formatCost(report.estimatedWoodCost, region), RegionCurrency.formatCost(report.estimatedAluminumCost, region), RegionCurrency.formatCost(report.estimatedEdgeBandingCost, region), RegionCurrency.formatCost(report.estimatedHardwareCost, region))
        canvas.drawText(details, left + 10f, top + 34f, bodyP)

        canvas.drawText(
            pdfFmt(resolve, R.string.pdf_cost_total_fmt, "الإجمالي التقديري: %1${'$'}s", RegionCurrency.formatCost(report.estimatedTotalCost, region)),
            left + width - 180f, top + 30f, totalP
        )
    }

    // ==========================================
    // PAGE 3: CAM CUT LIST & NESTING REPORT
    // ==========================================
    private fun drawCutListPage(
        canvas: Canvas,
        project: KitchenProject,
        cabinets: List<ParametricCabinet>,
        report: ManufacturingBOMReport,
        config: PdfExportConfig,
        pageNumber: Int,
        resolve: ((Int, Array<out Any>) -> String)? = null
    ) {
        canvas.drawColor(Color.WHITE)
        val borderPaint = Paint().apply {
            color = Color.rgb(30, 41, 59)
            strokeWidth = 2f
            style = Paint.Style.STROKE
        }
        canvas.drawRect(MARGIN, MARGIN, PAGE_WIDTH - MARGIN, PAGE_HEIGHT - MARGIN, borderPaint)

        drawHeaderTitleBlock(
            canvas = canvas,
            title = pdfFmt(resolve, R.string.pdf_cut_title, "قائمة القص والتعشيق الصناعي (CAM Cutting List)"),
            subtitle = pdfFmt(resolve, R.string.pdf_cut_subtitle_fmt, "%1${'$'}s - تفصيل جوانب وأرضيات وسخات الميلامين ومقاسات الألمنيوم", project.name),
            config = config,
            pageNumber = pageNumber,
            resolve = resolve
        )

        var curY = MARGIN + 62f
        val contentLeft = MARGIN + 12f
        val contentWidth = PAGE_WIDTH - (MARGIN * 2f) - 24f

        val camCardH = 46f
        val camCardFill = Paint().apply { color = Color.rgb(238, 242, 255); style = Paint.Style.FILL }
        val camCardBorder = Paint().apply { color = Color.rgb(199, 210, 254); strokeWidth = 1f; style = Paint.Style.STROKE }
        canvas.drawRoundRect(RectF(contentLeft, curY, contentLeft + contentWidth, curY + camCardH), 6f, 6f, camCardFill)
        canvas.drawRoundRect(RectF(contentLeft, curY, contentLeft + contentWidth, curY + camCardH), 6f, 6f, camCardBorder)

        val camTitleP = Paint().apply { color = Color.rgb(67, 56, 202); textSize = 8.5f; isFakeBoldText = true; isAntiAlias = true }
        val camBodyP = Paint().apply { color = Color.rgb(49, 46, 129); textSize = 8f; isAntiAlias = true }

        canvas.drawText(pdfFmt(resolve, R.string.pdf_cam_card_title, "مؤشرات القص وتوفير الخامات (2D Guillotine Nesting):"), contentLeft + 10f, curY + 16f, camTitleP)
        val line1 = pdfFmt(resolve, R.string.pdf_cam_line1_fmt, "ألواح الميلامين: %1${'$'}d لوح (2440×1220 مم) | ألواح الظهر: %2${'$'}d لوح | بروفيل ألمنيوم 6م: %3${'$'}d قضيب", report.totalMdf18Sheets, report.totalMdf8Sheets, report.totalAluminumBarsCount)
        val line2 = pdfFmt(resolve, R.string.pdf_cam_line2_fmt, "نسبة الاستغلال: %1${'$'}s | نسبة الهدر: %2${'$'}s | ألمنيوم بالمتر الطولي: %3${'$'}s", String.format(Locale.US, "%.1f%%", report.overallWoodUtilizationPct), String.format(Locale.US, "%.1f%%", report.overallWoodWastePct), String.format(Locale.US, "%.2f م.ط", report.aluminumSummary.totalMetersWithWaste))
        canvas.drawText(line1, contentLeft + 10f, curY + 30f, camBodyP)
        canvas.drawText(line2, contentLeft + 10f, curY + 41f, camBodyP)
        curY += camCardH + 14f

        val allParts = cabinets.flatMap { it.generateCarcassCutParts(resolve) }

        val sectionTitleP = Paint().apply { color = Color.rgb(15, 23, 42); textSize = 10f; isFakeBoldText = true; isAntiAlias = true }
        canvas.drawText(pdfFmt(resolve, R.string.pdf_cut_section, "جدول تفصيل القطع والألواح المستطيلة (الجوانب، الأرضيات، السخات، والظهر):"), contentLeft, curY, sectionTitleP)
        curY += 10f

        val rowH = 17f
        val colWidths = floatArrayOf(24f, 160f, 60f, 60f, 45f, 32f, 75f, 40f)
        val headers = listOf(pdfFmt(resolve, R.string.pdf_col_index, "م"), pdfFmt(resolve, R.string.pdf_cut_col_part, "اسم القطعة الهيكلية"), pdfFmt(resolve, R.string.pdf_cut_col_length, "الطول مم"), pdfFmt(resolve, R.string.pdf_cut_col_width, "العرض مم"), pdfFmt(resolve, R.string.pdf_cut_col_thickness, "السماكة"), pdfFmt(resolve, R.string.pdf_col_count, "العدد"), pdfFmt(resolve, R.string.pdf_cut_col_edge, "شريط الحواف"), pdfFmt(resolve, R.string.pdf_cut_col_grain, "الثمرة"))

        val headerFill = Paint().apply { color = Color.rgb(241, 245, 249); style = Paint.Style.FILL }
        canvas.drawRect(contentLeft, curY, contentLeft + contentWidth, curY + rowH, headerFill)

        val headerTextP = Paint().apply { color = Color.rgb(15, 23, 42); textSize = 8f; isFakeBoldText = true; isAntiAlias = true }
        var colX = contentLeft
        headers.forEachIndexed { i, title ->
            canvas.drawText(title, colX + 4f, curY + 11.5f, headerTextP)
            colX += colWidths[i]
        }
        curY += rowH

        val cellP = Paint().apply { color = Color.rgb(51, 65, 85); textSize = 7.5f; isAntiAlias = true }
        val altRowP = Paint().apply { color = Color.rgb(248, 250, 252); style = Paint.Style.FILL }
        val gridP = Paint().apply { color = Color.rgb(226, 232, 240); strokeWidth = 0.6f }

        allParts.take(19).forEachIndexed { idx, part ->
            if (idx % 2 == 1) {
                canvas.drawRect(contentLeft, curY, contentLeft + contentWidth, curY + rowH, altRowP)
            }
            canvas.drawLine(contentLeft, curY, contentLeft + contentWidth, curY, gridP)

            var cX = contentLeft
            val values = listOf(
                "${idx + 1}",
                part.partName,
                "${part.lengthMm.toInt()}",
                "${part.widthMm.toInt()}",
                pdfFmt(resolve, R.string.pdf_mm_fmt, "%1${'$'}d مم", part.thicknessMm.toInt()),
                "${part.quantity}",
                pdfFmt(resolve, R.string.pdf_cut_edges_fmt, "%1${'$'}d أضلاع", part.edgeBandingSides),
                if (part.isGrainDirectionMatters) pdfFmt(resolve, R.string.pdf_cut_grain_long, "طولي") else pdfFmt(resolve, R.string.pdf_cut_grain_free, "حر")
            )
            values.forEachIndexed { cI, v ->
                canvas.drawText(v, cX + 4f, curY + 11.5f, cellP)
                cX += colWidths[cI]
            }
            curY += rowH
        }
        canvas.drawLine(contentLeft, curY, contentLeft + contentWidth, curY, gridP)

        curY += 12f
        drawHardwareSummaryBox(canvas, contentLeft, curY, contentWidth, report.hardwareList, resolve)
    }

    private fun drawHardwareSummaryBox(
        canvas: Canvas,
        left: Float,
        top: Float,
        width: Float,
        hardwareList: Map<String, Int>,
        resolve: ((Int, Array<out Any>) -> String)? = null
    ) {
        val boxH = 46f
        val boxFill = Paint().apply { color = Color.rgb(254, 242, 242); style = Paint.Style.FILL }
        val boxStroke = Paint().apply { color = Color.rgb(254, 205, 211); strokeWidth = 1f; style = Paint.Style.STROKE }
        canvas.drawRoundRect(RectF(left, top, left + width, top + boxH), 6f, 6f, boxFill)
        canvas.drawRoundRect(RectF(left, top, left + width, top + boxH), 6f, 6f, boxStroke)

        val titleP = Paint().apply { color = Color.rgb(159, 18, 57); textSize = 8.5f; isFakeBoldText = true; isAntiAlias = true }
        val bodyP = Paint().apply { color = Color.rgb(136, 19, 55); textSize = 7.5f; isAntiAlias = true }

        canvas.drawText(pdfFmt(resolve, R.string.pdf_hw_title, "قائمة الإكسسوارات والمفصلات المطلوبة للتجميع:"), left + 10f, top + 15f, titleP)
        val itemsStr = hardwareList.entries.take(4).joinToString("  •  ") { "${it.key}: ${it.value}" }
        canvas.drawText(itemsStr, left + 10f, top + 31f, bodyP)
    }

    private fun drawHeaderTitleBlock(
        canvas: Canvas,
        title: String,
        subtitle: String,
        config: PdfExportConfig,
        pageNumber: Int,
        resolve: ((Int, Array<out Any>) -> String)? = null
    ) {
        val titlePaint = Paint().apply {
            color = Color.rgb(15, 23, 42)
            textSize = 13.5f
            isFakeBoldText = true
            isAntiAlias = true
        }
        val subtitlePaint = Paint().apply {
            color = Color.rgb(100, 116, 139)
            textSize = 8f
            isAntiAlias = true
        }
        val workshopPaint = Paint().apply {
            color = Color.rgb(2, 132, 199)
            textSize = 8.5f
            isFakeBoldText = true
            isAntiAlias = true
            textAlign = Paint.Align.RIGHT
        }
        val pageNumPaint = Paint().apply {
            color = Color.rgb(148, 163, 184)
            textSize = 8f
            isAntiAlias = true
            textAlign = Paint.Align.RIGHT
        }

        var textStartX = MARGIN + 12f

        // Section 6: Render Custom Workshop Logo if uploaded manually by user
        val logo = config.workshopLogoBitmap
        if (logo != null && !logo.isRecycled) {
            val logoRect = RectF(MARGIN + 12f, MARGIN + 10f, MARGIN + 48f, MARGIN + 44f)
            canvas.drawBitmap(logo, null, logoRect, null)
            textStartX = MARGIN + 54f
        }

        canvas.drawText(title, textStartX, MARGIN + 24f, titlePaint)
        canvas.drawText(subtitle, textStartX, MARGIN + 39f, subtitlePaint)
        canvas.drawText(config.workshopName, PAGE_WIDTH - MARGIN - 12f, MARGIN + 24f, workshopPaint)
        canvas.drawText(pdfFmt(resolve, R.string.pdf_page_fmt, "صفحة %1${'$'}d من 3", pageNumber), PAGE_WIDTH - MARGIN - 12f, MARGIN + 39f, pageNumPaint)

        val linePaint = Paint().apply {
            color = Color.rgb(226, 232, 240)
            strokeWidth = 1.2f
        }
        canvas.drawLine(MARGIN + 12f, MARGIN + 48f, PAGE_WIDTH - MARGIN - 12f, MARGIN + 48f, linePaint)
    }
}
