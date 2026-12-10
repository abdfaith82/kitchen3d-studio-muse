# Kitchen Validator — Blender add-on for Kitchen 3D Studio
#
# Mirrors the in-app pre-export validator
# (app/src/main/java/com/example/core/export/ExportValidator.kt)
# line by line: same categories, same naming rules, same transform
# split (location / rotation / scale separately), same roughness
# range [0.04, 1.0]. A scene that passes here passes there and vice
# versa. Keep the two in sync when a rule changes.
#
# Why these rules (real failure classes from the royal v2 render,
# ~/workspace/cloud-render/PHASE_C_ROYAL_V2_REPORT.md):
# - Naming drift breaks the render side, which keys materials and
#   parts on node/element names; a stray space or a Blender ".001"
#   duplicate suffix silently splits one cabinet into two.
# - Unapplied transforms are checked per axis because applying all
#   transforms blindly is not safe: a 45-degree cabinet is a design
#   choice, a sub-millimetre position is a rounding accident.
# - Collection placement: a hidden object that still exports renders
#   visibly; an object outside the export collection (or with no
#   matching element) has no finish identity.
# - Export settings: no meshes, no camera, roughness outside the
#   v2.0 PBR range, or a glass material that exports OPAQUE instead
#   of BLEND all produce a render that looks wrong with no error.
#   Since app v2.2 (exporter v1.6) a fresh app export cannot have
#   the glass case any more — every glass finish exports BLEND
#   (GltfCloudExporter.isExportGlass) — so this check now flags
#   only already-exported pre-v1.6 files, and the permanent fix is
#   a re-export with app v2.2+ (the local fix button still sets
#   BLEND on the material in this scene).
# - Extra rule (from the v2 report, not in the Kotlin validator):
#   meshes with no UV layer (no TEXCOORD_0) sample one constant
#   texel, so wood/marble textures render as flat colour. The app's
#   unit-cube export carries POSITION + NORMAL only.
#
# Validation only by default: the validator LISTS every problem and
# never silently succeeds while the scene is ambiguous. Fixes run
# only from the panel buttons, with an explicit dry-run mode and a
# confirmation for rename / delete / apply-transform steps.
#
# Blender CPU rendering is a working video route for this user.
# Muse Video generation is NOT available for this account in its
# region and returns 403 — do not present it as a working route.

bl_info = {
    "name": "Kitchen Validator",
    "author": "Kitchen 3D Studio",
    "version": (1, 0, 0),
    "blender": (4, 2, 0),
    "location": "3D Viewport > Sidebar > Kitchen",
    "description": "Pre-export validator for Kitchen 3D Studio glTF exports: naming, transforms, collections, export settings, missing/duplicate parts.",
    "category": "Import-Export",
}

import json
import math
import os
import re
import time

import bpy
from bpy.props import BoolProperty, EnumProperty, StringProperty
from bpy.types import AddonPreferences, Operator, Panel

# ---------------------------------------------------------------------------
# Rule constants — must match ExportValidator.kt
# ---------------------------------------------------------------------------

ROUGHNESS_MIN = 0.04
ROUGHNESS_MAX = 1.0

# Blender duplicate suffixes: ".001", ".002", ...
DUPLICATE_SUFFIX_RE = re.compile(r"\.\d{3}$")

# Sub-millimetre drift counts as "not a whole millimetre".
MM_EPSILON = 0.001

# Rotation tolerance (degrees) for the "multiple of 90" check.
ROTATION_EPSILON_DEG = 0.001

# Scale tolerance: 1.0 is "applied".
SCALE_EPSILON = 1e-6

EXPORTER_VERSION = "1.6"

CATEGORIES = (
    "NAMING",
    "UNAPPLIED_TRANSFORM",
    "COLLECTION_PLACEMENT",
    "EXPORT_SETTINGS",
    "MISSING_OR_DUPLICATE_PART",
)

CATEGORY_LABELS = {
    "NAMING": "Naming",
    "UNAPPLIED_TRANSFORM": "Unapplied transform",
    "COLLECTION_PLACEMENT": "Collection placement",
    "EXPORT_SETTINGS": "Export settings",
    "MISSING_OR_DUPLICATE_PART": "Missing / duplicate part",
}

# Node labels that are structural, not element parts (floor, walls,
# ceiling, ...). Mirrors ExportValidator.isStructuralSourceId.
STRUCTURAL_PREFIXES = ("wall_", "backsplash-", "ceiling-cove-led-", "ceiling-spot-")
STRUCTURAL_NAMES = {"floor", "ceiling", "ceiling-tray"}


def is_structural_source_id(source_id):
    if source_id in STRUCTURAL_NAMES:
        return True
    return any(source_id.startswith(prefix) for prefix in STRUCTURAL_PREFIXES)


def source_id_of(name):
    return name.split(":", 1)[0] if ":" in name else name


def sanitize_export_name(value):
    """Trim, replace whitespace runs with underscores, strip a Blender
    duplicate suffix. Mirrors ExportValidator.sanitizeExportName."""
    trimmed = value.strip()
    no_spaces = re.sub(r"\s+", "_", trimmed)
    return DUPLICATE_SUFFIX_RE.sub("", no_spaces)


def dedupe_name(base, used):
    if base not in used:
        return base
    n = 2
    while "%s_%d" % (base, n) in used:
        n += 1
    return "%s_%d" % (base, n)


def is_fractional_mm(metres):
    """True when a Blender-unit (metre) value is not a whole millimetre."""
    mm = metres * 1000.0
    return abs(mm - round(mm)) > MM_EPSILON


def make_issue(category, label, message_en, message_ar, fixable, fix_action, sub_check=None):
    return {
        "category": category,
        "label": label,
        "message_en": message_en,
        "message_ar": message_ar,
        "fixable": fixable,
        "fix_action": fix_action,
        "sub_check": sub_check,
    }


# ---------------------------------------------------------------------------
# Rule checks (pure functions over bpy.data objects — no operators here)
# ---------------------------------------------------------------------------

def check_naming(obj, issues):
    """Flag leading/trailing whitespace, spaces, and .001 suffixes.
    Mirrors ExportValidator.checkNaming / checkExportIdentifier."""
    name = obj.name
    if name != name.strip():
        issues.append(make_issue(
            "NAMING", name,
            'Name "%s" has leading/trailing whitespace — fixed by trimming.' % name,
            'الاسم «%s» يبدأ أو ينتهي بمسافة — سيُقصّ الاسم عند الإصلاح.' % name,
            True, "FIX_NAMING",
        ))
    if " " in name.strip():
        issues.append(make_issue(
            "NAMING", name,
            'Name "%s" contains spaces — fixed by replacing spaces with underscores.' % name,
            'الاسم «%s» فيه مسافات — تُستبدل بشرطة سفلية عند الإصلاح.' % name,
            True, "FIX_NAMING",
        ))
    if DUPLICATE_SUFFIX_RE.search(name.strip()):
        issues.append(make_issue(
            "NAMING", name,
            'Name "%s" has a Blender duplicate suffix (.001) — stripped and re-numbered on fix.' % name,
            'الاسم «%s» فيه لاحقة تكرار من Blender (.001) — تُزال ويُعاد الترقيم عند الإصلاح.' % name,
            True, "FIX_NAMING",
        ))


def check_transforms(obj, issues):
    """Location / rotation / scale separately — never all at once.
    Mirrors ExportValidator.checkUnappliedTransforms.
    Location: sub-millimetre position (fractional mm).
    Rotation: rotation about Z not a multiple of 90 degrees.
    Scale: any component not 1.0 (or zero / negative)."""
    name = obj.name
    loc = obj.location
    if any(is_fractional_mm(v) for v in loc):
        issues.append(make_issue(
            "UNAPPLIED_TRANSFORM", name,
            'Object "%s" location is not whole millimetres (%.4f, %.4f, %.4f) — snap it to the nearest millimetre.' % (name, loc[0], loc[1], loc[2]),
            'موضع الكائن «%s» ليس عدداً صحيحاً بالمليمتر — قرّبه لأقرب مليمتر.' % name,
            False, "SHOW_TRANSFORM_GUIDANCE", "LOCATION",
        ))
    rot_z_deg = math.degrees(obj.rotation_euler[2])
    normalized = rot_z_deg % 360.0
    nearest = round(normalized / 90.0) * 90.0
    if abs(normalized - nearest) > ROTATION_EPSILON_DEG:
        issues.append(make_issue(
            "UNAPPLIED_TRANSFORM", name,
            'Object "%s" Z rotation is %.2f°, not a multiple of 90° — exported as-is, but non-orthogonal rotation breaks wall alignment.' % (name, rot_z_deg),
            'زاوية الكائن «%s» هي %.2f° وليست من مضاعفات 90° — الدوران غير المتعامد يكسر محاذاة الجدران.' % (name, rot_z_deg),
            False, "SHOW_TRANSFORM_GUIDANCE", "ROTATION",
        ))
    scale = obj.scale
    if any(v <= 0.0 or abs(v - 1.0) > SCALE_EPSILON for v in scale):
        issues.append(make_issue(
            "UNAPPLIED_TRANSFORM", name,
            'Object "%s" has unapplied scale (%.4f, %.4f, %.4f) — apply scale (Ctrl+A > Scale) or reset it to 1.0 before export.' % (name, scale[0], scale[1], scale[2]),
            'الكائن «%s» له مقياس غير مطبّق (%.4f، %.4f، %.4f) — طبّق المقياس أو أعده إلى 1.0 قبل التصدير.' % (name, scale[0], scale[1], scale[2]),
            False, "SHOW_TRANSFORM_GUIDANCE", "SCALE",
        ))


def check_collection_placement(obj, export_collection_name, issues):
    """Hidden objects that still export, and objects outside the
    export collection. Mirrors ExportValidator.checkCollectionPlacement."""
    name = obj.name
    if obj.hide_render:
        issues.append(make_issue(
            "COLLECTION_PLACEMENT", name,
            'Object "%s" is hidden from render but will still export and appear in the render — unhide it or delete it before exporting.' % name,
            'الكائن «%s» مخفي عن الرندر لكنه سيُصدَّر ويظهر فيه — أظهره أو احذفه قبل التصدير.' % name,
            False, "SHOW_COLLECTION_GUIDANCE",
        ))
    if export_collection_name:
        in_export = any(coll.name == export_collection_name for coll in obj.users_collection)
        if not in_export and obj.type == "MESH":
            issues.append(make_issue(
                "COLLECTION_PLACEMENT", name,
                'Mesh "%s" is not in the export collection "%s" — move it there or exclude it explicitly.' % (name, export_collection_name),
                'المجسّم «%s» ليس في مجموعة التصدير «%s» — انقله إليها أو استبعده صراحة.' % (name, export_collection_name),
                False, "SHOW_COLLECTION_GUIDANCE",
            ))


def _is_glass_finish(*sources):
    """True when any of the given Blender data-blocks carries a glass
    finish identity in the glTF extras the app writes: node extras
    (finishId / materialClass) land on the object as custom
    properties, material extras on the material. Mirrors the v1.6
    rule (GltfCloudExporter.isExportGlass): materialClass == "glass",
    i.e. a real glass part or a finish id containing "glass"
    (live_glass_front, smoked_glass). Defensive: a scene without
    those properties simply returns False."""
    for source in sources:
        if source is None:
            continue
        try:
            material_class = source.get("materialClass")
            if material_class is not None and str(material_class).lower() == "glass":
                return True
            finish_id = source.get("finishId")
            if finish_id is not None and "glass" in str(finish_id).lower():
                return True
        except Exception:
            continue
    return False


def check_materials(obj, issues):
    """Roughness outside [0.04, 1.0]; glass materials that would export
    OPAQUE instead of BLEND; mesh with no material assigned.
    Mirrors ExportValidator.checkExportSettings (roughness / glass).
    v1.6: a fresh app export cannot have the glass case (the exporter
    writes BLEND for every glass finish), so this now flags only
    already-exported pre-v1.6 files — fixed permanently by
    re-exporting with app v2.2+."""
    if obj.type != "MESH":
        return
    if not obj.data.materials:
        issues.append(make_issue(
            "MISSING_OR_DUPLICATE_PART", obj.name,
            'Mesh "%s" has no material assigned.' % obj.name,
            'المجسّم «%s» بلا مادة معيّنة.' % obj.name,
            False, "NONE",
        ))
        return
    for slot in obj.data.materials:
        if slot is None:
            issues.append(make_issue(
                "MISSING_OR_DUPLICATE_PART", obj.name,
                'Mesh "%s" has an empty material slot.' % obj.name,
                'المجسّم «%s» فيه خانة مادة فارغة.' % obj.name,
                False, "NONE",
            ))
            continue
        if slot.use_nodes:
            bsdf = next(
                (n for n in slot.node_tree.nodes if n.type == "BSDF_PRINCIPLED"),
                None,
            )
            if bsdf is not None:
                roughness = bsdf.inputs["Roughness"].default_value
                if roughness < ROUGHNESS_MIN or roughness > ROUGHNESS_MAX:
                    issues.append(make_issue(
                        "EXPORT_SETTINGS", obj.name,
                        'Material "%s" on "%s" has roughness %.3f, outside the accepted range [0.04, 1.0] — clamped to [0.04, 1.0] on fix.' % (slot.name, obj.name, roughness),
                        'خشونة المادة «%s» على «%s» هي %.3f خارج النطاق المقبول [0.04، 1.0] — ستُقصّ عند الإصلاح.' % (slot.name, obj.name, roughness),
                        True, "FIX_EXPORT_SETTINGS",
                    ))
                transmission = bsdf.inputs["Transmission Weight"].default_value \
                    if "Transmission Weight" in bsdf.inputs else 0.0
                # v1.6: the finish identity in the glTF extras counts
                # too — a pre-v1.6 export named its opaque glass
                # materials finish_d7e3ea_2 / finish_1e252d_6, with no
                # "glass" in the name and no transmission, so the name
                # check alone would miss exactly the 8 parts from
                # Abd's v1.5 file. A window pane is glass here as well:
                # no exemption, mirroring the app side.
                is_glass = transmission > 0.0 or "glass" in slot.name.lower() or \
                    _is_glass_finish(obj, slot)
                if is_glass and slot.blend_method != "BLEND":
                    issues.append(make_issue(
                        "EXPORT_SETTINGS", obj.name,
                        'Glass material "%s" on "%s" uses blend method %s, not BLEND — it will export OPAQUE and render as a solid panel. Fixed permanently by re-exporting with app v2.2 (exporter v1.6), which exports every glass finish as BLEND; or apply Fix Export Settings here.' % (slot.name, obj.name, slot.blend_method),
                        'المادة الزجاجية «%s» على «%s» تستخدم طريقة مزج %s بدلاً من BLEND — ستُصدَّر معتمة. الحل الدائم: إعادة التصدير من التطبيق v2.2 (المصدِّر v1.6)؛ أو طبّق «إصلاح إعدادات التصدير» هنا.' % (slot.name, obj.name, slot.blend_method),
                        True, "FIX_EXPORT_SETTINGS",
                    ))


def check_mesh_uvs(obj, issues):
    """Extra rule from the royal v2 report: a mesh with no UV layer
    (no TEXCOORD_0) samples one constant texel, so wood/marble
    textures render as flat colour."""
    if obj.type != "MESH":
        return
    if not obj.data.uv_layers:
        issues.append(make_issue(
            "EXPORT_SETTINGS", obj.name,
            'Mesh "%s" has no UV layer (no TEXCOORD_0) — textures will render as a single flat colour. Add a UV map (Smart UV Project) before export.' % obj.name,
            'المجسّم «%s» بلا طبقة UV — ستظهر الخامات بلون مسطّح واحد. أضف خريطة UV قبل التصدير.' % obj.name,
            False, "NONE",
        ))


def check_missing_or_duplicate(objects, issues):
    """Duplicate base names (Blender auto-renames to .001, which the
    naming rule catches; this catches two objects that only differ by
    the suffix) and mesh objects with no mesh data."""
    seen = {}
    for obj in objects:
        base = DUPLICATE_SUFFIX_RE.sub("", obj.name)
        if base in seen:
            issues.append(make_issue(
                "MISSING_OR_DUPLICATE_PART", obj.name,
                'Object "%s" duplicates "%s" apart from a Blender .001 suffix — the nodes will collide on export.' % (obj.name, seen[base]),
                'الكائن «%s» مكرر لـ «%s» عدا لاحقة .001 — ستتداخل العقد عند التصدير.' % (obj.name, seen[base]),
                True, "FIX_NAMING",
            ))
        else:
            seen[base] = obj.name
        if obj.type == "MESH" and obj.data is not None and len(obj.data.polygons) == 0:
            issues.append(make_issue(
                "MISSING_OR_DUPLICATE_PART", obj.name,
                'Mesh "%s" has no polygons — it will not appear in the render at all.' % obj.name,
                'المجسّم «%s» بلا مضلعات — لن يظهر في الرندر إطلاقاً.' % obj.name,
                False, "NONE",
            ))


def validate_scene(scene, export_collection_name=None):
    """Validates a scene (or the export collection's objects) and
    returns a list of issue dicts, in deterministic order. Never
    raises for an empty scene: it reports it instead."""
    issues = []
    objects = list(scene.objects)
    mesh_objects = [o for o in objects if o.type == "MESH"]

    # Export settings — scene level. Mirrors ExportValidator.checkExportSettings.
    if not mesh_objects:
        issues.append(make_issue(
            "EXPORT_SETTINGS", "scene",
            "The scene has no mesh objects — only an empty room will export.",
            "المشهد لا يحتوي على أي مجسّم — سيُصدَّر غرفة فارغة فقط.",
            False, "NONE",
        ))
    if scene.camera is None:
        issues.append(make_issue(
            "EXPORT_SETTINGS", "camera",
            "No camera in the scene — the view angle will not be saved in the file.",
            "لا توجد كاميرا في المشهد — لن تُحفظ زاوية العرض في الملف.",
            False, "NONE",
        ))

    for obj in objects:
        check_naming(obj, issues)
        check_transforms(obj, issues)
        check_collection_placement(obj, export_collection_name, issues)
        check_materials(obj, issues)
        check_mesh_uvs(obj, issues)
    check_missing_or_duplicate(objects, issues)
    return issues


def issues_by_category(issues):
    grouped = {category: [] for category in CATEGORIES}
    for issue in issues:
        grouped[issue["category"]].append(issue)
    return grouped


# ---------------------------------------------------------------------------
# Fixes (explicit user action only — never silent, dry-run supported)
# ---------------------------------------------------------------------------

def fix_naming(scene, dry_run=True):
    """Trim, replace spaces with underscores, strip .001 suffixes,
    de-duplicate deterministically. Returns a list of (old, new) renames.
    Mirrors ExportValidator.fixNaming."""
    renames = []
    used_final = set()
    for obj in scene.objects:
        clean = sanitize_export_name(obj.name)
        # Recompute against names already fixed in this pass.
        new = dedupe_name(clean, used_final)
        used_final.add(new)
        if new != obj.name:
            renames.append((obj.name, new))
            if not dry_run:
                obj.name = new
    return renames


def fix_export_settings(scene, dry_run=True):
    """Clamp Principled roughness into [0.04, 1.0] and set glass
    materials to BLEND. Returns a list of human-readable change notes.
    Mirrors ExportValidator.fixExportSettings. Materials are reached
    through the mesh objects that use them first, so the finish
    identity in the object's glTF extras can identify a glass
    material (see check_materials) — a pre-v1.6 opaque glass material
    has no "glass" in its name, and the check flags it from the
    object's extras; the fix must see the same identity or the button
    would preview nothing for a flagged material. Materials no mesh
    uses are fixed afterwards from their own extras only."""
    changes = []
    seen = set()

    def fix_one(mat, obj):
        if mat is None or id(mat) in seen:
            return
        seen.add(id(mat))
        if not mat.use_nodes:
            return
        bsdf = next(
            (n for n in mat.node_tree.nodes if n.type == "BSDF_PRINCIPLED"),
            None,
        )
        if bsdf is None:
            return
        roughness = bsdf.inputs["Roughness"].default_value
        if roughness < ROUGHNESS_MIN or roughness > ROUGHNESS_MAX:
            clamped = min(max(roughness, ROUGHNESS_MIN), ROUGHNESS_MAX)
            changes.append('Material "%s": roughness %.3f -> %.3f' % (mat.name, roughness, clamped))
            if not dry_run:
                bsdf.inputs["Roughness"].default_value = clamped
        transmission = bsdf.inputs["Transmission Weight"].default_value \
            if "Transmission Weight" in bsdf.inputs else 0.0
        # v1.6: the finish identity in the glTF extras counts too
        # (see check_materials) — a pre-v1.6 opaque glass material
        # has no "glass" in its name.
        is_glass = transmission > 0.0 or "glass" in mat.name.lower() or \
            _is_glass_finish(obj, mat)
        if is_glass and mat.blend_method != "BLEND":
            changes.append('Material "%s": blend method %s -> BLEND' % (mat.name, mat.blend_method))
            if not dry_run:
                mat.blend_method = "BLEND"

    # Materials through their using objects first (object extras
    # carry the finish identity), then any material no mesh uses.
    for obj in bpy.data.objects:
        if getattr(obj, "type", None) != "MESH":
            continue
        try:
            materials = list(obj.data.materials)
        except Exception:
            continue
        for mat in materials:
            fix_one(mat, obj)
    for mat in bpy.data.materials:
        fix_one(mat, None)
    return changes


# ---------------------------------------------------------------------------
# Deterministic export + manifest
# ---------------------------------------------------------------------------

def default_export_path(scene, export_dir):
    """Deterministic output path by scene name: <dir>/<scene>.gltf."""
    safe = sanitize_export_name(scene.name) or "kitchen"
    return os.path.join(export_dir, "%s.gltf" % safe)


def write_manifest(path, scene, issues, export_path):
    """Manifest JSON alongside the export, for downstream ingestion."""
    manifest = {
        "generator": "Kitchen Validator Blender add-on 1.0.0",
        "exporterVersion": EXPORTER_VERSION,
        "scene": scene.name,
        "exportPath": export_path,
        "exportedAt": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
        "objectCount": len(scene.objects),
        "meshCount": len([o for o in scene.objects if o.type == "MESH"]),
        "validation": {
            "issueCount": len(issues),
            "categories": sorted({i["category"] for i in issues}),
            "issues": [
                {
                    "category": i["category"],
                    "label": i["label"],
                    "messageEn": i["message_en"],
                    "fixable": i["fixable"],
                }
                for i in issues
            ],
        },
    }
    manifest_path = os.path.splitext(path)[0] + ".manifest.json"
    with open(manifest_path, "w", encoding="utf-8") as f:
        json.dump(manifest, f, ensure_ascii=False, indent=2)
    return manifest_path


def export_gltf(scene, export_dir, export_collection_name=None):
    """Fixed-rule glTF export: deterministic path, Y-up, UVs + normals,
    materials exported, source scene state preserved (no apply of
    transforms, no destructive cleanup). Returns (path, issues)."""
    os.makedirs(export_dir, exist_ok=True)
    path = default_export_path(scene, export_dir)
    issues = validate_scene(scene, export_collection_name)
    bpy.ops.export_scene.gltf(
        filepath=path,
        export_format="GLTF_SEPARATE",
        export_yup=True,
        export_apply=False,
        export_texcoords=True,
        export_normals=True,
        export_materials="EXPORT",
        use_selection=False,
    )
    write_manifest(path, scene, issues, path)
    return path, issues


# ---------------------------------------------------------------------------
# Add-on preferences (persisted) + scene properties
# ---------------------------------------------------------------------------

class KitchenValidatorPreferences(AddonPreferences):
    bl_idname = __package__

    export_dir: StringProperty(
        name="Export directory",
        description="Default folder for deterministic glTF exports",
        subtype="DIR_PATH",
        default=os.path.join(os.path.expanduser("~"), "kitchen-exports"),
    )
    dry_run_default: BoolProperty(
        name="Dry run by default",
        description="Fix buttons only preview changes until dry run is switched off",
        default=True,
    )

    def draw(self, context):
        layout = self.layout
        layout.prop(self, "export_dir")
        layout.prop(self, "dry_run_default")


# ---------------------------------------------------------------------------
# Operators — clear idnames, labels, descriptions; fail with actionable
# messages, never silently succeed.
# ---------------------------------------------------------------------------

class KITCHEN_OT_validate(Operator):
    """Run the pre-export validation and list every problem found."""
    bl_idname = "kitchen.validate"
    bl_label = "Validate Scene"
    bl_description = "Check naming, transforms, collections, export settings and missing/duplicate parts; lists every problem, fixes nothing"
    bl_options = {"REGISTER", "UNDO"}

    def execute(self, context):
        scene = context.scene
        export_collection = getattr(scene, "kitchen_export_collection", None)
        # EnumProperty returns the collection NAME string, not the collection.
        collection_name = export_collection if export_collection else None
        issues = validate_scene(scene, collection_name)
        scene["kitchen_validator_issues"] = json.dumps(issues, ensure_ascii=False)
        scene["kitchen_validator_issue_count"] = len(issues)
        if issues:
            grouped = issues_by_category(issues)
            summary = ", ".join(
                "%s: %d" % (cat, len(grouped[cat]))
                for cat in CATEGORIES if grouped[cat]
            )
            self.report({"WARNING"}, "Validation found %d issue(s) — %s" % (len(issues), summary))
        else:
            self.report({"INFO"}, "Validation passed: no issues found")
        return {"FINISHED"}


class KITCHEN_OT_fix_naming(Operator):
    """Fix naming issues: trim, spaces to underscores, strip .001 suffixes, de-duplicate."""
    bl_idname = "kitchen.fix_naming"
    bl_label = "Fix Naming"
    bl_description = "Rename objects: trim whitespace, replace spaces with underscores, strip Blender .001 suffixes, de-duplicate deterministically"
    bl_options = {"REGISTER", "UNDO"}

    dry_run: BoolProperty(
        name="Dry run",
        description="Preview the renames without changing anything",
        default=True,
    )

    def invoke(self, context, event):
        prefs = context.preferences.addons[__package__].preferences
        self.dry_run = prefs.dry_run_default
        return self.execute(context)

    def execute(self, context):
        renames = fix_naming(context.scene, dry_run=self.dry_run)
        if not renames:
            self.report({"INFO"}, "Naming: nothing to fix")
            return {"FINISHED"}
        for old, new in renames:
            print('Kitchen Validator rename: "%s" -> "%s"' % (old, new))
        if self.dry_run:
            self.report(
                {"INFO"},
                "Dry run: %d rename(s) previewed in the console — switch dry run off to apply" % len(renames),
            )
        else:
            self.report({"INFO"}, "Naming fixed: %d object(s) renamed" % len(renames))
        return {"FINISHED"}


class KITCHEN_OT_fix_export_settings(Operator):
    """Fix export settings: clamp roughness to [0.04, 1.0], set glass materials to BLEND."""
    bl_idname = "kitchen.fix_export_settings"
    bl_label = "Fix Export Settings"
    bl_description = "Clamp material roughness into [0.04, 1.0] and set glass materials to BLEND alpha mode"
    bl_options = {"REGISTER", "UNDO"}

    dry_run: BoolProperty(
        name="Dry run",
        description="Preview the changes without changing anything",
        default=True,
    )

    def invoke(self, context, event):
        prefs = context.preferences.addons[__package__].preferences
        self.dry_run = prefs.dry_run_default
        return self.execute(context)

    def execute(self, context):
        changes = fix_export_settings(context.scene, dry_run=self.dry_run)
        if not changes:
            self.report({"INFO"}, "Export settings: nothing to fix")
            return {"FINISHED"}
        for change in changes:
            print("Kitchen Validator fix: %s" % change)
        if self.dry_run:
            self.report(
                {"INFO"},
                "Dry run: %d change(s) previewed in the console — switch dry run off to apply" % len(changes),
            )
        else:
            self.report({"INFO"}, "Export settings fixed: %d change(s)" % len(changes))
        return {"FINISHED"}


class KITCHEN_OT_export_gltf(Operator):
    """Export glTF with fixed rules and write a manifest JSON alongside it."""
    bl_idname = "kitchen.export_gltf"
    bl_label = "Export glTF"
    bl_description = "Export the scene as glTF with fixed rules (Y-up, UVs, normals, materials) to a deterministic path and write a manifest JSON"
    bl_options = {"REGISTER"}

    def execute(self, context):
        scene = context.scene
        prefs = context.preferences.addons[__package__].preferences
        export_collection = getattr(scene, "kitchen_export_collection", None)
        # EnumProperty returns the collection NAME string, not the collection.
        collection_name = export_collection if export_collection else None
        try:
            path, issues = export_gltf(scene, prefs.export_dir, collection_name)
        except Exception as exc:  # noqa: BLE001 — report, never silently succeed
            self.report({"ERROR"}, "glTF export failed: %s" % exc)
            return {"CANCELLED"}
        scene["kitchen_validator_issues"] = json.dumps(issues, ensure_ascii=False)
        scene["kitchen_validator_issue_count"] = len(issues)
        if issues:
            self.report(
                {"WARNING"},
                "Exported to %s with %d validation issue(s) recorded in the manifest" % (path, len(issues)),
            )
        else:
            self.report({"INFO"}, "Exported to %s (validation clean)" % path)
        return {"FINISHED"}


# ---------------------------------------------------------------------------
# Panel — simple checklist, one fix button per fixable class
# ---------------------------------------------------------------------------

class KITCHEN_PT_validator(Panel):
    bl_label = "Kitchen Validator"
    bl_idname = "KITCHEN_PT_validator"
    bl_space_type = "VIEW_3D"
    bl_region_type = "UI"
    bl_category = "Kitchen"

    def draw(self, context):
        layout = self.layout
        scene = context.scene
        issues = []
        raw = scene.get("kitchen_validator_issues")
        if raw:
            try:
                issues = json.loads(raw)
            except (ValueError, TypeError):
                issues = []
        grouped = issues_by_category(issues)

        layout.operator("kitchen.validate", icon="CHECKMARK")
        if issues:
            layout.label(text="Found %d issue(s):" % len(issues), icon="ERROR")
            for category in CATEGORIES:
                count = len(grouped[category])
                if count:
                    layout.label(text="  %s: %d" % (CATEGORY_LABELS[category], count))
            for issue in issues[:10]:
                layout.label(text="  • %s: %s" % (issue["label"], issue["message_en"]))
            if len(issues) > 10:
                layout.label(text="  … and %d more (see console / manifest)" % (len(issues) - 10))
        else:
            layout.label(text="No issues recorded — run Validate.", icon="INFO")

        layout.separator()
        layout.label(text="Fixes (explicit — nothing is automatic):")
        fix_naming_row = layout.row()
        fix_naming_row.operator("kitchen.fix_naming", icon="SORTALPHA")
        fix_settings_row = layout.row()
        fix_settings_row.operator("kitchen.fix_export_settings", icon="MATERIAL")
        layout.label(text="Transforms & collections: manual — see the issue text.")
        layout.separator()
        layout.prop(scene, "kitchen_export_collection", text="Export collection")
        layout.operator("kitchen.export_gltf", icon="EXPORT")


# ---------------------------------------------------------------------------
# Registration — clean register/unregister with reload support
# ---------------------------------------------------------------------------

CLASSES = (
    KitchenValidatorPreferences,
    KITCHEN_OT_validate,
    KITCHEN_OT_fix_naming,
    KITCHEN_OT_fix_export_settings,
    KITCHEN_OT_export_gltf,
    KITCHEN_PT_validator,
)


def register():
    for cls in CLASSES:
        bpy.utils.register_class(cls)
    bpy.types.Scene.kitchen_export_collection = EnumProperty(
        name="Export collection",
        description="Only objects in this collection are expected at export; empty means the whole scene",
        items=lambda self, context: [
            (coll.name, coll.name, "") for coll in bpy.data.collections
        ],
    )


def unregister():
    for cls in reversed(CLASSES):
        try:
            bpy.utils.unregister_class(cls)
        except RuntimeError:
            pass
    if hasattr(bpy.types.Scene, "kitchen_export_collection"):
        del bpy.types.Scene.kitchen_export_collection


if __name__ == "__main__":
    register()
