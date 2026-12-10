package com.example.core.export

import com.example.core.filament.live.LiveCamera
import com.example.core.filament.live.LivePart
import com.example.domain.model.KitchenElement
import com.example.domain.model.MaterialFinish
import com.example.domain.repository.KitchenProject
import kotlin.math.abs

/**
 * Pre-export validator for the cloud-render glTF export (Phase C).
 *
 * Validation only: [validateExport] LISTS every problem it finds and
 * never silently succeeds while the scene is ambiguous. It never
 * auto-fixes anything by itself — the safe auto-fixes live in
 * [fixNaming] / [fixExportSettings] and run only when the user taps
 * the matching button in the export dialog (KitchenStudioScreen).
 *
 * The rules mirror tools/blender/kitchen_validator.py line by line
 * (same categories, same naming rules, same transform split, same
 * roughness range) so a scene that passes here passes there and vice
 * versa. Keep the two in sync when a rule changes.
 *
 * Why these rules (real failure classes from the royal v2 render):
 * - Naming drift breaks the Blender side, which keys materials and
 *   parts on node/element names; a stray space or a Blender ".001"
 *   duplicate suffix silently splits one cabinet into two.
 * - Unapplied transforms are checked per axis (location / rotation /
 *   scale separately) because applying all transforms blindly is not
 *   safe: a 45-degree cabinet is a design choice, a sub-millimetre
 *   position is a rounding accident — they need different fixes.
 * - Collection placement: a hidden element whose parts still export
 *   renders visibly in Blender, and an orphan part (no matching
 *   element in extras.kitchenElements) has no finish identity.
 * - Export settings: an empty project, a room with a zero dimension,
 *   a missing camera, or roughness outside the range the v2.0 PBR
 *   pipeline accepts all produce a render that looks wrong with no
 *   error anywhere. A glass finish used to belong here too — v2.1
 *   flagged 8 glass-finish parts that exported OPAQUE — but since
 *   exporter v1.6 (app v2.2) the exporter treats every glass finish
 *   as BLEND ([GltfCloudExporter.isExportGlass]), so the rule can no
 *   longer fire on a fresh export and is gone from this validator
 *   (see the note in [checkExportSettings]); the Blender-side check
 *   still flags already-exported (pre-v1.6) files and tells the user
 *   to re-export.
 */
object ExportValidator {

    /** Roughness range the v2.0 PBR pipeline accepts (pre-existing v2.0 test rule). */
    const val ROUGHNESS_MIN = 0.04f
    const val ROUGHNESS_MAX = 1.0f

    /** Blender duplicate suffixes: ".001", ".002", ... */
    internal val DUPLICATE_SUFFIX_REGEX = Regex("""\.\d{3}$""")

    /** Sub-millimetre drift counts as "not a whole millimetre". */
    private const val MM_EPSILON = 0.001f

    /** A part whose size disagrees with its element by more than this (mm) has baked scale. */
    private const val PART_SIZE_MISMATCH_MM = 0.5f

    /** Node labels that are structural, not element parts (floor, walls, ceiling, ...). */
    private fun isStructuralSourceId(sourceId: String): Boolean {
        return sourceId == "floor" ||
            sourceId == "ceiling" ||
            sourceId == "ceiling-tray" ||
            sourceId.startsWith("wall_") ||
            sourceId.startsWith("backsplash-") ||
            sourceId.startsWith("ceiling-cove-led-") ||
            sourceId.startsWith("ceiling-spot-")
    }

    enum class ExportIssueCategory {
        NAMING,
        UNAPPLIED_TRANSFORM,
        COLLECTION_PLACEMENT,
        EXPORT_SETTINGS,
        MISSING_OR_DUPLICATE_PART
    }

    /** The transform split: location, rotation and scale are checked separately, never all at once. */
    enum class TransformSubCheck {
        LOCATION,
        ROTATION,
        SCALE
    }

    /**
     * What the dialog may do about an issue. NONE means manual work
     * (the dialog shows guidance text instead of a button); the FIX_*
     * actions are the only safe auto-fixes.
     */
    enum class ExportFixAction {
        NONE,
        FIX_NAMING,
        FIX_EXPORT_SETTINGS,
        SHOW_TRANSFORM_GUIDANCE,
        SHOW_COLLECTION_GUIDANCE
    }

    data class ExportIssue(
        val category: ExportIssueCategory,
        val label: String,
        val messageAr: String,
        val messageEn: String,
        val fixable: Boolean,
        val fixAction: ExportFixAction,
        val transformSubCheck: TransformSubCheck? = null
    )

    /**
     * Validates exactly what would be exported: [parts] must be the
     * parts [GltfCloudExporter.buildExportParts] builds (LOW + fine
     * details, cutaway + chandelier filters applied). Prefer
     * [GltfCloudExporter.validateForExport], which builds the parts
     * itself, over calling this with hand-built parts.
     *
     * [camera] is nullable so the "missing camera" rule can fire; pass
     * the live camera whenever one exists.
     */
    fun validateExport(
        project: KitchenProject,
        parts: List<LivePart>,
        camera: LiveCamera? = null
    ): List<ExportIssue> {
        val issues = ArrayList<ExportIssue>()
        val elementById = project.elements.associateBy { it.id }
        val partsBySourceId = parts.groupBy { it.label.substringBefore(':') }

        checkNaming(project, parts, issues)
        checkUnappliedTransforms(project, parts, partsBySourceId, issues)
        checkCollectionPlacement(project, parts, elementById, issues)
        checkExportSettings(project, parts, camera, issues)
        checkMissingOrDuplicateParts(project, parts, partsBySourceId, issues)
        return issues
    }

    private fun checkNaming(
        project: KitchenProject,
        parts: List<LivePart>,
        issues: MutableList<ExportIssue>
    ) {
        for (element in project.elements) {
            // Ids and node labels are export identifiers: spaces and
            // Blender duplicate suffixes break the Blender side. Display
            // names legitimately contain spaces ("Base 60"), so only
            // leading/trailing whitespace is flagged on names.
            checkExportIdentifier(element.id, element.id, issues)
            if (element.name != element.name.trim()) {
                issues.add(
                    ExportIssue(
                        category = ExportIssueCategory.NAMING,
                        label = element.id,
                        messageAr = "اسم العنصر «${element.name}» يبدأ أو ينتهي بمسافة — سيُقصّ الاسم عند الإصلاح.",
                        messageEn = "Element name \"${element.name}\" has leading/trailing whitespace — fixed by trimming.",
                        fixable = true,
                        fixAction = ExportFixAction.FIX_NAMING
                    )
                )
            }
        }
        for (part in parts) {
            val label = part.label
            if (label != label.trim()) {
                issues.add(
                    ExportIssue(
                        category = ExportIssueCategory.NAMING,
                        label = label,
                        messageAr = "اسم العقدة «$label» يبدأ أو ينتهي بمسافة — سيُقصّ الاسم عند الإصلاح.",
                        messageEn = "Node name \"$label\" has leading/trailing whitespace — fixed by trimming.",
                        fixable = true,
                        fixAction = ExportFixAction.FIX_NAMING
                    )
                )
            }
            if (' ' in label.trim()) {
                issues.add(
                    ExportIssue(
                        category = ExportIssueCategory.NAMING,
                        label = label,
                        messageAr = "اسم العقدة «$label» فيه مسافات — تُستبدل بشرطة سفلية عند الإصلاح.",
                        messageEn = "Node name \"$label\" contains spaces — fixed by replacing spaces with underscores.",
                        fixable = true,
                        fixAction = ExportFixAction.FIX_NAMING
                    )
                )
            }
        }
    }

    private fun checkExportIdentifier(
        value: String,
        label: String,
        issues: MutableList<ExportIssue>
    ) {
        if (value != value.trim()) {
            issues.add(
                ExportIssue(
                    category = ExportIssueCategory.NAMING,
                    label = label,
                    messageAr = "المعرّف «$value» يبدأ أو ينتهي بمسافة — سيُقصّ الاسم عند الإصلاح.",
                    messageEn = "Identifier \"$value\" has leading/trailing whitespace — fixed by trimming.",
                    fixable = true,
                    fixAction = ExportFixAction.FIX_NAMING
                )
            )
        }
        if (' ' in value.trim()) {
            issues.add(
                ExportIssue(
                    category = ExportIssueCategory.NAMING,
                    label = label,
                    messageAr = "المعرّف «$value» فيه مسافات — تُستبدل بشرطة سفلية عند الإصلاح.",
                    messageEn = "Identifier \"$value\" contains spaces — fixed by replacing spaces with underscores.",
                    fixable = true,
                    fixAction = ExportFixAction.FIX_NAMING
                )
            )
        }
        if (DUPLICATE_SUFFIX_REGEX.containsMatchIn(value.trim())) {
            issues.add(
                ExportIssue(
                    category = ExportIssueCategory.NAMING,
                    label = label,
                    messageAr = "المعرّف «$value» فيه لاحقة تكرار من Blender (.001) — تُزال ويُعاد الترقيم عند الإصلاح.",
                    messageEn = "Identifier \"$value\" has a Blender duplicate suffix (.001) — stripped and re-numbered on fix.",
                    fixable = true,
                    fixAction = ExportFixAction.FIX_NAMING
                )
            )
        }
    }

    private fun checkUnappliedTransforms(
        project: KitchenProject,
        parts: List<LivePart>,
        partsBySourceId: Map<String, List<LivePart>>,
        issues: MutableList<ExportIssue>
    ) {
        for (element in project.elements) {
            // LOCATION — sub-millimetre position: a rounding accident,
            // never a design choice. Checked on its own, never merged
            // with rotation/scale.
            if (isFractionalMm(element.position.x) ||
                isFractionalMm(element.position.y) ||
                isFractionalMm(element.position.z)
            ) {
                issues.add(
                    ExportIssue(
                        category = ExportIssueCategory.UNAPPLIED_TRANSFORM,
                        label = element.id,
                        messageAr = "موضع العنصر «${element.name}» ليس عدداً صحيحاً بالمليمتر (${element.position.x}، ${element.position.y}، ${element.position.z}) — قرّبه لأقرب مليمتر في محرر الأبعاد.",
                        messageEn = "Element \"${element.name}\" position is not whole millimetres (${element.position.x}, ${element.position.y}, ${element.position.z}) — snap it to the nearest millimetre in the dimension editor.",
                        fixable = false,
                        fixAction = ExportFixAction.SHOW_TRANSFORM_GUIDANCE,
                        transformSubCheck = TransformSubCheck.LOCATION
                    )
                )
            }
            // ROTATION — non-orthogonal rotation (not a multiple of 90°).
            val normalized = ((element.rotationY % 360f) + 360f) % 360f
            val nearestRightAngle = kotlin.math.round(normalized / 90f) * 90f
            if (abs(normalized - nearestRightAngle) > 0.001f) {
                issues.add(
                    ExportIssue(
                        category = ExportIssueCategory.UNAPPLIED_TRANSFORM,
                        label = element.id,
                        messageAr = "زاوية العنصر «${element.name}» هي ${element.rotationY}° وليست من مضاعفات 90° — الدوران غير المتعامد يُصدَّر كما هو لكنه يكسر محاذاة الجدران؛ أدره لـ ${nearestRightAngle.toInt()}° إن كان ذلك مقصوداً.",
                        messageEn = "Element \"${element.name}\" rotation is ${element.rotationY}°, not a multiple of 90° — exported as-is, but non-orthogonal rotation breaks wall alignment; rotate to ${nearestRightAngle.toInt()}° if that was intended.",
                        fixable = false,
                        fixAction = ExportFixAction.SHOW_TRANSFORM_GUIDANCE,
                        transformSubCheck = TransformSubCheck.ROTATION
                    )
                )
            }
            // SCALE — zero or fractional dimensions.
            if (element.dimensions.x <= 0f || element.dimensions.y <= 0f || element.dimensions.z <= 0f ||
                isFractionalMm(element.dimensions.x) ||
                isFractionalMm(element.dimensions.y) ||
                isFractionalMm(element.dimensions.z)
            ) {
                issues.add(
                    ExportIssue(
                        category = ExportIssueCategory.UNAPPLIED_TRANSFORM,
                        label = element.id,
                        messageAr = "أبعاد العنصر «${element.name}» غير صالحة (${element.dimensions.x}×${element.dimensions.y}×${element.dimensions.z} مم) — صفر أو كسر مليمتر؛ صحّح الأبعاد في محرر الأبعاد.",
                        messageEn = "Element \"${element.name}\" dimensions are invalid (${element.dimensions.x}x${element.dimensions.y}x${element.dimensions.z} mm) — zero or fractional millimetre; correct them in the dimension editor.",
                        fixable = false,
                        fixAction = ExportFixAction.SHOW_TRANSFORM_GUIDANCE,
                        transformSubCheck = TransformSubCheck.SCALE
                    )
                )
            }
            // Part-level SCALE — a carcass part whose baked size does
            // not match its element's dimensions.
            for (part in partsBySourceId[element.id].orEmpty()) {
                if (part.label.substringAfter(':') != "carcass") continue
                val sizeMm = floatArrayOf(
                    part.sizeM[0] * 1000f,
                    part.sizeM[1] * 1000f,
                    part.sizeM[2] * 1000f
                )
                val expected = floatArrayOf(
                    element.dimensions.x,
                    element.dimensions.y,
                    element.dimensions.z
                )
                if (sizeMm.indices.any { abs(sizeMm[it] - expected[it]) > PART_SIZE_MISMATCH_MM }) {
                    issues.add(
                        ExportIssue(
                            category = ExportIssueCategory.UNAPPLIED_TRANSFORM,
                            label = part.label,
                            messageAr = "حجم جزء carcass للعنصر «${element.name}» (${sizeMm[0]}×${sizeMm[1]}×${sizeMm[2]} مم) لا يطابق أبعاد العنصر (${expected[0]}×${expected[1]}×${expected[2]} مم) — مقياس مطبّق في الجزء.",
                            messageEn = "Carcass part size for \"${element.name}\" (${sizeMm[0]}x${sizeMm[1]}x${sizeMm[2]} mm) does not match the element dimensions (${expected[0]}x${expected[1]}x${expected[2]} mm) — baked-in scale.",
                            fixable = false,
                            fixAction = ExportFixAction.SHOW_TRANSFORM_GUIDANCE,
                            transformSubCheck = TransformSubCheck.SCALE
                        )
                    )
                }
                // Part-level ROTATION — the part's baked rotation
                // disagrees with its element's rotation.
                val partRot = ((part.rotationYDeg % 360f) + 360f) % 360f
                val elementRot = ((element.rotationY % 360f) + 360f) % 360f
                if (abs(partRot - elementRot) > 0.01f && abs(partRot - elementRot - 360f) > 0.01f) {
                    issues.add(
                        ExportIssue(
                            category = ExportIssueCategory.UNAPPLIED_TRANSFORM,
                            label = part.label,
                            messageAr = "دوران الجزء «${part.label}» (${part.rotationYDeg}°) لا يطابق دوران العنصر (${element.rotationY}°).",
                            messageEn = "Part \"${part.label}\" rotation (${part.rotationYDeg}°) does not match its element rotation (${element.rotationY}°).",
                            fixable = false,
                            fixAction = ExportFixAction.SHOW_TRANSFORM_GUIDANCE,
                            transformSubCheck = TransformSubCheck.ROTATION
                        )
                    )
                }
            }
        }
        // Any part with a zero or negative size, whatever its element.
        for (part in parts) {
            if (part.sizeM.any { it <= 0f }) {
                issues.add(
                    ExportIssue(
                        category = ExportIssueCategory.UNAPPLIED_TRANSFORM,
                        label = part.label,
                        messageAr = "الجزء «${part.label}» له حجم صفر أو سالب — لن يظهر في الرندر.",
                        messageEn = "Part \"${part.label}\" has a zero or negative size — it will not render.",
                        fixable = false,
                        fixAction = ExportFixAction.SHOW_TRANSFORM_GUIDANCE,
                        transformSubCheck = TransformSubCheck.SCALE
                    )
                )
            }
        }
    }

    private fun checkCollectionPlacement(
        project: KitchenProject,
        parts: List<LivePart>,
        elementById: Map<String, KitchenElement>,
        issues: MutableList<ExportIssue>
    ) {
        val exportedSourceIds = parts.map { it.label.substringBefore(':') }.toSet()
        for (element in project.elements) {
            // Hidden in the app, still exported: Blender will show it.
            if (!element.isVisible && element.id in exportedSourceIds) {
                issues.add(
                    ExportIssue(
                        category = ExportIssueCategory.COLLECTION_PLACEMENT,
                        label = element.id,
                        messageAr = "العنصر «${element.name}» مخفي في التطبيق لكن أجزاءه ستُصدَّر وتظهر في الرندر — أظهره أو احذفه قبل التصدير.",
                        messageEn = "Element \"${element.name}\" is hidden in the app but its parts will still export and appear in the render — unhide it or delete it before exporting.",
                        fixable = false,
                        fixAction = ExportFixAction.SHOW_COLLECTION_GUIDANCE
                    )
                )
            }
        }
        for (part in parts) {
            val sourceId = part.label.substringBefore(':')
            if (sourceId !in elementById && !isStructuralSourceId(sourceId)) {
                issues.add(
                    ExportIssue(
                        category = ExportIssueCategory.COLLECTION_PLACEMENT,
                        label = part.label,
                        messageAr = "الجزء «${part.label}» لا يوجد عنصر مطابق له في بيانات المشروع (extras.kitchenElements) — جزء يتيم بلا هوية تشطيب.",
                        messageEn = "Part \"${part.label}\" has no matching element in the project data (extras.kitchenElements) — an orphan part with no finish identity.",
                        fixable = false,
                        fixAction = ExportFixAction.SHOW_COLLECTION_GUIDANCE
                    )
                )
            }
        }
    }

    private fun checkExportSettings(
        project: KitchenProject,
        parts: List<LivePart>,
        camera: LiveCamera?,
        issues: MutableList<ExportIssue>
    ) {
        if (project.elements.isEmpty()) {
            issues.add(
                ExportIssue(
                    category = ExportIssueCategory.EXPORT_SETTINGS,
                    label = "project",
                    messageAr = "المشروع لا يحتوي على أي عنصر — سيُصدَّر غرفة فارغة فقط.",
                    messageEn = "The project has no elements — only an empty room will export.",
                    fixable = false,
                    fixAction = ExportFixAction.NONE
                )
            )
        }
        val room = project.room
        if (room.widthMm <= 0f || room.depthMm <= 0f || room.heightMm <= 0f) {
            issues.add(
                ExportIssue(
                    category = ExportIssueCategory.EXPORT_SETTINGS,
                    label = "room",
                    messageAr = "أبعاد الغرفة غير صالحة (${room.widthMm}×${room.depthMm}×${room.heightMm} مم) — صحّحها في إعدادات الغرفة قبل التصدير.",
                    messageEn = "Room dimensions are invalid (${room.widthMm}x${room.depthMm}x${room.heightMm} mm) — fix them in Room settings before exporting.",
                    fixable = false,
                    fixAction = ExportFixAction.NONE
                )
            )
        }
        if (camera == null) {
            issues.add(
                ExportIssue(
                    category = ExportIssueCategory.EXPORT_SETTINGS,
                    label = "camera",
                    messageAr = "لا توجد كاميرا للتصدير — لن تُحفظ زاوية العرض في الملف.",
                    messageEn = "No camera for the export — the view angle will not be saved in the file.",
                    fixable = false,
                    fixAction = ExportFixAction.NONE
                )
            )
        }
        for (part in parts) {
            // Roughness outside [0.04, 1.0] (pre-existing v2.0 test rule).
            if (part.roughness < ROUGHNESS_MIN || part.roughness > ROUGHNESS_MAX) {
                issues.add(
                    ExportIssue(
                        category = ExportIssueCategory.EXPORT_SETTINGS,
                        label = part.label,
                        messageAr = "خشونة الجزء «${part.label}» هي ${part.roughness} خارج النطاق المقبول [0.04، 1.0] — ستُقصّ لـ [0.04، 1.0] عند الإصلاح.",
                        messageEn = "Part \"${part.label}\" roughness is ${part.roughness}, outside the accepted range [0.04, 1.0] — clamped to [0.04, 1.0] on fix.",
                        fixable = true,
                        fixAction = ExportFixAction.FIX_EXPORT_SETTINGS
                    )
                )
            }
            // v2.2 / exporter v1.6 — NO glass rule any more, on purpose.
            // Before v1.6 this flagged every glass-finish part that was
            // not a glass part (8 issues in Abd's v1.5 file, all
            // fixable:false, so the dialog could only offer "export
            // despite warnings"). The exporter now derives BLEND from
            // the same finish classification
            // ([GltfCloudExporter.isExportGlass]: materialClass ==
            // "glass"), so a glass finish CANNOT export OPAQUE any
            // more — the issue is fixed by re-exporting, not by a
            // button in this dialog. Keeping the rule would mean
            // flagging parts the exporter already handles, and
            // re-adding a window-glass exemption would re-introduce
            // the silent inconsistency the v2.1 code had (the pane
            // used the same opaque material 2 as the flagged doors
            // but was exempted). Window panes get the BLEND
            // treatment too: the export is a render source, not the
            // LOW live view, so a window must be transparent in
            // Blender. The Blender-side check
            // (tools/blender/kitchen_validator.py, check_materials)
            // still flags already-exported pre-v1.6 files, where the
            // fix IS a re-export with app v2.2+.
        }
    }

    private fun checkMissingOrDuplicateParts(
        project: KitchenProject,
        parts: List<LivePart>,
        partsBySourceId: Map<String, List<LivePart>>,
        issues: MutableList<ExportIssue>
    ) {
        val duplicateIds = project.elements.groupingBy { it.id }.eachCount()
            .filter { it.value > 1 }.keys
        for (id in duplicateIds) {
            issues.add(
                ExportIssue(
                    category = ExportIssueCategory.MISSING_OR_DUPLICATE_PART,
                    label = id,
                    messageAr = "معرّف العنصر «$id» مكرر ${project.elements.count { it.id == id }} مرات — كل عنصر يجب أن يكون له معرّف فريد.",
                    messageEn = "Element id \"$id\" is duplicated ${project.elements.count { it.id == id }} times — every element needs a unique id.",
                    fixable = true,
                    fixAction = ExportFixAction.FIX_NAMING
                )
            )
        }
        val duplicateLabels = parts.groupingBy { it.label }.eachCount()
            .filter { it.value > 1 }.keys
        for (label in duplicateLabels) {
            issues.add(
                ExportIssue(
                    category = ExportIssueCategory.MISSING_OR_DUPLICATE_PART,
                    label = label,
                    messageAr = "اسم العقدة «$label» مكرر ${parts.count { it.label == label }} مرات في التصدير — ستتداخل العقد في Blender.",
                    messageEn = "Node name \"$label\" is duplicated ${parts.count { it.label == label }} times in the export — the nodes will collide in Blender.",
                    fixable = true,
                    fixAction = ExportFixAction.FIX_NAMING
                )
            )
        }
        for (element in project.elements) {
            if (partsBySourceId[element.id].isNullOrEmpty()) {
                issues.add(
                    ExportIssue(
                        category = ExportIssueCategory.MISSING_OR_DUPLICATE_PART,
                        label = element.id,
                        messageAr = "العنصر «${element.name}» ليس له أي جزء في التصدير — لن يظهر في الرندر إطلاقاً.",
                        messageEn = "Element \"${element.name}\" has no parts in the export — it will not appear in the render at all.",
                        fixable = false,
                        fixAction = ExportFixAction.NONE
                    )
                )
            }
        }
    }

    private fun isFractionalMm(value: Float): Boolean {
        return abs(value - kotlin.math.round(value)) > MM_EPSILON
    }

    /**
     * Safe auto-fix for naming only (runs on user tap, never silently).
     * Trims, replaces whitespace runs with underscores, strips Blender
     * duplicate suffixes, and de-duplicates ids deterministically in
     * list order (second occurrence gets "_2", third "_3", ...).
     * Display names are only trimmed (their internal spaces are
     * legitimate); project/room data is untouched.
     */
    fun fixNaming(project: KitchenProject): KitchenProject {
        val usedIds = HashSet<String>()
        val fixedElements = project.elements.map { element ->
            val cleanId = sanitizeExportName(element.id)
            val dedupedId = dedupeName(cleanId, usedIds)
            usedIds.add(dedupedId)
            element.copy(
                id = dedupedId,
                name = element.name.trim()
            )
        }
        return project.copy(elements = fixedElements)
    }

    /** Safe auto-fix for export settings only: clamps every finish roughness into [0.04, 1.0]. */
    fun fixExportSettings(project: KitchenProject): KitchenProject {
        val fixedElements = project.elements.map { element ->
            element.copy(
                material = clampFinishRoughness(element.material),
                countertopMaterial = element.countertopMaterial?.let { clampFinishRoughness(it) }
            )
        }
        val fixedRoom = project.room.copy(
            floorMaterial = clampFinishRoughness(project.room.floorMaterial),
            wallFinish = clampFinishRoughness(project.room.wallFinish)
        )
        return project.copy(elements = fixedElements, room = fixedRoom)
    }

    /** Applies both safe auto-fixes (naming, then export settings). */
    fun applySafeFixes(project: KitchenProject): KitchenProject {
        return fixExportSettings(fixNaming(project))
    }

    internal fun sanitizeExportName(value: String): String {
        val trimmed = value.trim()
        val noSpaces = trimmed.replace(Regex("\\s+"), "_")
        return DUPLICATE_SUFFIX_REGEX.replace(noSpaces, "")
    }

    private fun dedupeName(base: String, used: Set<String>): String {
        if (base !in used) return base
        var n = 2
        while ("${base}_$n" in used) n++
        return "${base}_$n"
    }

    private fun clampFinishRoughness(finish: MaterialFinish): MaterialFinish {
        return if (finish.roughness < ROUGHNESS_MIN || finish.roughness > ROUGHNESS_MAX) {
            finish.copy(roughness = finish.roughness.coerceIn(ROUGHNESS_MIN, ROUGHNESS_MAX))
        } else {
            finish
        }
    }
}
