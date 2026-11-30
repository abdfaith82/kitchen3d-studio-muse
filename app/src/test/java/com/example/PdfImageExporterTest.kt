package com.example

import android.content.Context
import android.graphics.BitmapFactory
import androidx.test.core.app.ApplicationProvider
import com.example.core.cam.ParametricCabinet
import com.example.core.export.ImageExporter
import com.example.core.export.PdfBlueprintExporter
import com.example.data.repository.KitchenProjectRepositoryImpl
import com.example.domain.model.RoomStructure
import com.example.domain.repository.KitchenProject
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Ignore
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Phase E step 5 sub-slice 2 — PDF / image exporter byte tests (audit F-08).
 *
 * Before this file the only PDF-adjacent test rendered the blueprint
 * bitmap and checked its size (595×842); the bytes of the PDF file
 * itself were never tested, and ImageExporter had zero test coverage —
 * a corrupt or empty PDF would have shipped silently. These tests
 * generate a real project, export real bytes to a temp file, and assert
 * on the bytes: the %PDF header, the %%EOF trailer, the page-object
 * count, and (for images) the JPEG magic bytes plus decodable
 * dimensions. No assertion depends on exact pixel values or on text
 * embedded in the PDF stream.
 *
 * NOTE (2026-11-30): the five PDF-export tests below are @Ignore-d, not
 * deleted. android.graphics.pdf.PdfDocument's constructor throws
 * IllegalStateException under Robolectric 4.18.1 without the nativeruntime
 * artifact on the test runtime classpath — the class already carries
 * @GraphicsMode(NATIVE), but the artifact itself is missing. Two CI
 * attempts (runs 46444075968, 46446223575) confirmed both the failure and
 * that the annotation alone does not fix it.
 *
 * RE-ENABLE ATTEMPT FAILED (2026-11-30, run 46459597976): adding
 * testRuntimeOnly("org.robolectric:nativeruntime:4.18.1") and removing the
 * @Ignore lines did NOT fix it — all 5 tests still failed with
 * IllegalStateException at startPage. Root cause, verified against the
 * Robolectric nativeruntime javadoc: the artifact ships NO PdfDocument JNI
 * natives at all, so nativeCreateDocument() returns 0 and startPage's
 * throwIfClosed() throws ("document is closed!"). The constructor itself
 * runs (CloseGuard opens), which is why the failure moved from the
 * constructor to startPage. Do NOT retry the nativeruntime step. These
 * tests can only go live if Robolectric ships PdfDocument natives or they
 * move to instrumented (androidTest) tests. The three bitmap / JPEG tests
 * in this file run and pass without it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
// PdfDocument's constructor throws IllegalStateException in Robolectric's
// legacy graphics mode (its native PDF writer is unavailable there); the
// native graphics mode provides the real AOSP implementation, so the
// exported bytes are genuine %PDF output, not a shadow stub.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PdfImageExporterTest {

    private val repository = KitchenProjectRepositoryImpl(dao = null)

    private fun sampleProject(): KitchenProject =
        KitchenProjectRepositoryImpl.createLShapedTemplate()

    private fun sampleCabinets() = listOf(
        ParametricCabinet(id = "c1", name = "خزانة 60 سم", widthMm = 600f, heightMm = 850f, depthMm = 600f),
        ParametricCabinet(id = "c2", name = "خزانة أدراج 80 سم", widthMm = 800f, heightMm = 850f, depthMm = 600f, numberOfDrawers = 3)
    )

    private fun tempDir() = Files.createTempDirectory("pdf_export_test").toFile()

    /** Counts "/Type /Page" page objects ("/Type /Pages" is the tree node, not a page). */
    private fun pageCount(pdfBytes: ByteArray): Int {
        val text = String(pdfBytes, Charsets.ISO_8859_1)
        return Regex("/Type\\s*/Page\\b").findAll(text).count()
    }

    @Test
    @Ignore("PdfDocument needs the Robolectric nativeruntime artifact: "
    + "its constructor throws IllegalStateException without it "
    + "(CI runs 46444075968, 46446223575). Re-enable by adding "
    + "testRuntimeOnly(\"org.robolectric:nativeruntime:4.18.1\") "
    + "to app/build.gradle.kts; @GraphicsMode(NATIVE) above is "
    + "already in place for that.")
    fun `default export is a valid 3-page PDF`() {
        val project = sampleProject()
        val bom = repository.generateBillOfMaterials(project)
        val file = tempDir().resolve("blueprint.pdf")

        PdfBlueprintExporter.exportToPdfFile(
            file = file,
            project = project,
            bom = bom,
            cabinets = sampleCabinets()
        )

        assertTrue(file.exists())
        val bytes = file.readBytes()
        assertTrue("PDF is unexpectedly small (${bytes.size} bytes)", bytes.size > 1000)
        assertEquals("%PDF-", String(bytes.copyOfRange(0, 5), Charsets.US_ASCII))
        assertTrue("PDF has no %%EOF trailer", String(bytes, Charsets.ISO_8859_1).contains("%%EOF"))
        // Default config: blueprint + BOM + cut list = 3 pages.
        assertEquals(3, pageCount(bytes))
    }

    @Test
    @Ignore("PdfDocument needs the Robolectric nativeruntime artifact: "
    + "its constructor throws IllegalStateException without it "
    + "(CI runs 46444075968, 46446223575). Re-enable by adding "
    + "testRuntimeOnly(\"org.robolectric:nativeruntime:4.18.1\") "
    + "to app/build.gradle.kts; @GraphicsMode(NATIVE) above is "
    + "already in place for that.")
    fun `blueprint-only export is a valid 1-page PDF`() {
        val project = sampleProject()
        val bom = repository.generateBillOfMaterials(project)
        val file = tempDir().resolve("blueprint_only.pdf")

        PdfBlueprintExporter.exportToPdfFile(
            file = file,
            project = project,
            bom = bom,
            cabinets = sampleCabinets(),
            config = PdfBlueprintExporter.PdfExportConfig(
                includeBlueprint = true,
                includeBom = false,
                includeCutList = false
            )
        )

        val bytes = file.readBytes()
        assertEquals("%PDF-", String(bytes.copyOfRange(0, 5), Charsets.US_ASCII))
        assertTrue(String(bytes, Charsets.ISO_8859_1).contains("%%EOF"))
        assertEquals(1, pageCount(bytes))
    }

    @Test
    @Ignore("PdfDocument needs the Robolectric nativeruntime artifact: "
    + "its constructor throws IllegalStateException without it "
    + "(CI runs 46444075968, 46446223575). Re-enable by adding "
    + "testRuntimeOnly(\"org.robolectric:nativeruntime:4.18.1\") "
    + "to app/build.gradle.kts; @GraphicsMode(NATIVE) above is "
    + "already in place for that.")
    fun `bom-only export is a valid 1-page PDF`() {
        val project = sampleProject()
        val bom = repository.generateBillOfMaterials(project)
        val file = tempDir().resolve("bom_only.pdf")

        PdfBlueprintExporter.exportToPdfFile(
            file = file,
            project = project,
            bom = bom,
            cabinets = sampleCabinets(),
            config = PdfBlueprintExporter.PdfExportConfig(
                includeBlueprint = false,
                includeBom = true,
                includeCutList = false
            )
        )

        val bytes = file.readBytes()
        assertEquals("%PDF-", String(bytes.copyOfRange(0, 5), Charsets.US_ASCII))
        assertEquals(1, pageCount(bytes))
    }

    @Test
    @Ignore("PdfDocument needs the Robolectric nativeruntime artifact: "
    + "its constructor throws IllegalStateException without it "
    + "(CI runs 46444075968, 46446223575). Re-enable by adding "
    + "testRuntimeOnly(\"org.robolectric:nativeruntime:4.18.1\") "
    + "to app/build.gradle.kts; @GraphicsMode(NATIVE) above is "
    + "already in place for that.")
    fun `empty project exports a valid PDF instead of crashing`() {
        val project = KitchenProject(
            id = "empty_proj",
            name = "مطبخ فارغ",
            room = RoomStructure(),
            elements = emptyList()
        )
        val bom = repository.generateBillOfMaterials(project)
        val file = tempDir().resolve("empty.pdf")

        PdfBlueprintExporter.exportToPdfFile(
            file = file,
            project = project,
            bom = bom,
            cabinets = emptyList()
        )

        val bytes = file.readBytes()
        assertTrue(bytes.isNotEmpty())
        assertEquals("%PDF-", String(bytes.copyOfRange(0, 5), Charsets.US_ASCII))
        assertEquals(3, pageCount(bytes))
    }

    @Test
    @Ignore("PdfDocument needs the Robolectric nativeruntime artifact: "
    + "its constructor throws IllegalStateException without it "
    + "(CI runs 46444075968, 46446223575). Re-enable by adding "
    + "testRuntimeOnly(\"org.robolectric:nativeruntime:4.18.1\") "
    + "to app/build.gradle.kts; @GraphicsMode(NATIVE) above is "
    + "already in place for that.")
    fun `two exports of the same project have the same page structure`() {
        val project = sampleProject()
        val bom = repository.generateBillOfMaterials(project)
        val dir = tempDir()
        val first = dir.resolve("first.pdf")
        val second = dir.resolve("second.pdf")

        PdfBlueprintExporter.exportToPdfFile(first, project, bom, sampleCabinets())
        PdfBlueprintExporter.exportToPdfFile(second, project, bom, sampleCabinets())

        val firstBytes = first.readBytes()
        val secondBytes = second.readBytes()
        assertEquals("%PDF-", String(firstBytes.copyOfRange(0, 5), Charsets.US_ASCII))
        assertEquals("%PDF-", String(secondBytes.copyOfRange(0, 5), Charsets.US_ASCII))
        assertEquals(pageCount(firstBytes), pageCount(secondBytes))
        assertEquals(firstBytes.size, secondBytes.size)
    }

    @Test
    fun `render3DPreviewBitmap returns the requested dimensions`() {
        val bitmap = PdfBlueprintExporter.render3DPreviewBitmap(
            project = sampleProject(),
            widthPx = 800,
            heightPx = 500
        )
        assertEquals(800, bitmap.width)
        assertEquals(500, bitmap.height)
        assertFalse(bitmap.isRecycled)
    }

    @Test
    fun `image exporter writes decodable JPEG bytes at the source dimensions`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val source = PdfBlueprintExporter.render3DPreviewBitmap(
            project = sampleProject(),
            widthPx = 320,
            heightPx = 180
        )

        val file = ImageExporter.exportBitmapToJpgFile(context, source, "test kitchen")

        assertTrue(file.exists())
        assertTrue("expected a .jpg file, got ${file.name}", file.name.endsWith(".jpg"))
        assertTrue("expected RENDER_ prefix, got ${file.name}", file.name.startsWith("RENDER_"))
        val bytes = file.readBytes()
        assertTrue(bytes.size > 100)
        // JPEG magic: FF D8 FF.
        assertEquals(0xFF, bytes[0].toInt() and 0xFF)
        assertEquals(0xD8, bytes[1].toInt() and 0xFF)
        assertEquals(0xFF, bytes[2].toInt() and 0xFF)
        val decoded = BitmapFactory.decodeFile(file.absolutePath)
        assertNotNull("exported JPEG is not decodable", decoded)
        assertEquals(320, decoded!!.width)
        assertEquals(180, decoded.height)
    }

    @Test
    fun `image exporter sanitizes spaces in the project name`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val source = PdfBlueprintExporter.render3DPreviewBitmap(
            project = sampleProject(),
            widthPx = 64,
            heightPx = 64
        )

        val file = ImageExporter.exportBitmapToJpgFile(context, source, "my kitchen v2")

        assertFalse("filename must not contain spaces: ${file.name}", file.name.contains(" "))
        assertTrue(file.name.contains("my_kitchen_v2"))
        assertNotNull(BitmapFactory.decodeFile(file.absolutePath))
    }
}
