package com.example.presentation.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DataObject
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.i18n.KitchenRegion
import com.example.core.i18n.RegionCurrency
import com.example.data.remote.KitchenCostCalculator
import com.example.domain.model.ElementCategory
import com.example.domain.model.KitchenElementType

enum class CatalogTextureBackground(
    val id: String,
    val titleRes: Int,
    val drawableRes: Int?
) {
    NONE("dark_cad", R.string.cat_bg_none, null),
    CARRARA_MARBLE("marble", R.string.cat_bg_marble, R.drawable.img_texture_carrara_marble_1794207893112),
    NATURAL_OAK("oak_wood", R.string.cat_bg_oak, R.drawable.img_texture_natural_oak_wood_1794207893591),
    BLACK_GALAXY("granite", R.string.cat_bg_granite, R.drawable.img_texture_black_galaxy_granite_1794207894395)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CatalogBottomSheet(
    region: KitchenRegion = KitchenRegion.MENA_GULF,
    onSelectType: (KitchenElementType) -> Unit,
    onDismiss: () -> Unit,
    onSelectForDragPlacement: ((KitchenElementType) -> Unit)? = null,
    onExportJson: (() -> Unit)? = null,
    onOpenPhotoCabinetDesigner: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var selectedCategory by rememberSaveable(stateSaver = nullableEnumStateSaver(ElementCategory.entries)) { mutableStateOf<ElementCategory?>(null) } // null = All or selected
    var activeCategory by rememberSaveable(stateSaver = enumStateSaver(ElementCategory.entries)) { mutableStateOf(ElementCategory.BASE_CABINET) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var showAllCategories by rememberSaveable { mutableStateOf(false) }
    var showCornersOnly by rememberSaveable { mutableStateOf(false) }
    var showDrawersOnly by rememberSaveable { mutableStateOf(false) }
    var selectedTextureBg by rememberSaveable(stateSaver = enumStateSaver(CatalogTextureBackground.entries)) { mutableStateOf(CatalogTextureBackground.NATURAL_OAK) }

    val allUnits = remember { KitchenElementType.values().toList() }
    // Localized titles for search + display (Batch 11): stringResource in
    // the body, NOT inside a remember calculation — @Composable calls are
    // not allowed inside remember.
    val localizedTitles = allUnits.associateWith { stringResource(it.titleRes) }
    val cornerCount = remember(allUnits) { allUnits.count { it.isCornerUnit } }
    val drawerCount = remember(allUnits) { allUnits.count { it.code.contains("drawer") } }

    // v1.5 — the sheet used to open half-expanded (ModalBottomSheet default):
    // on a phone only the header sliver was visible and the title + buttons
    // were crushed into a 60dp column (seen in the v1.4 video). It now opens
    // fully, and the header is two rows so nothing can clip.
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = AppColors.Background,
        contentColor = Color.White,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .imePadding()
        ) {
            // Header with total library count badge — v1.5: two rows. The old
            // single Row (title + badge + two buttons + close) exceeded the
            // phone width, so the title was crushed word-by-word into a
            // ~60dp vertical sliver at the right edge (v1.4 video).
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.cat_title),
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 2
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = AppColors.AccentDark.copy(alpha = 0.25f)
                        ) {
                            Text(
                                text = stringResource(R.string.cat_count_fmt, allUnits.size),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = AppColors.Accent,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.cat_close), tint = AppColors.TextSecondary)
                    }
                }
                Text(
                    text = stringResource(R.string.cat_subtitle),
                    fontSize = 11.sp,
                    color = AppColors.TextSecondary
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (onOpenPhotoCabinetDesigner != null) {
                        Button(
                            onClick = {
                                onDismiss()
                                onOpenPhotoCabinetDesigner()
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = AppColors.WarningDark),
                            modifier = Modifier
                                .height(34.dp)
                                .testTag("catalog_open_photo_cabinet_designer_btn")
                        ) {
                            Text(stringResource(R.string.cat_photo_designer), fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1)
                        }
                    }
                    if (onExportJson != null) {
                        OutlinedButton(
                            onClick = onExportJson,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = AppColors.Accent),
                            border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.AccentDark),
                            modifier = Modifier
                                .height(34.dp)
                                .testTag("catalog_export_json_btn")
                        ) {
                            Icon(Icons.Default.DataObject, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.cat_export_json), fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Quick Search Input
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text(stringResource(R.string.cat_search_hint), fontSize = 12.sp, color = AppColors.TextSecondary) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = AppColors.Accent, modifier = Modifier.size(18.dp)) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Default.Close, contentDescription = stringResource(R.string.cat_clear), tint = AppColors.TextSecondary, modifier = Modifier.size(16.dp))
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = AppColors.Accent,
                    unfocusedBorderColor = AppColors.SurfaceVariant,
                    focusedContainerColor = AppColors.Surface,
                    unfocusedContainerColor = AppColors.Surface,
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("catalog_search_input")
            )

            Spacer(modifier = Modifier.height(8.dp))

            // Photorealistic Material Swatch Background Selector (رخام، خشب، جرانيت)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(R.string.cat_texture_label),
                    fontSize = 11.sp,
                    color = AppColors.TextSecondary,
                    fontWeight = FontWeight.SemiBold
                )
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    items(CatalogTextureBackground.values(), key = { it }) { bg ->
                        val isSelected = selectedTextureBg == bg
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = AppColors.Surface,
                            border = BorderStroke(
                                if (isSelected) 2.dp else 1.dp,
                                if (isSelected) AppColors.Accent else AppColors.SurfaceVariant
                            ),
                            modifier = Modifier
                                // Phase D Slice 1 (audit F14) — 48dp touch target.
                                .height(48.dp)
                                .clickable { selectedTextureBg = bg }
                                .testTag("catalog_bg_swatch_${bg.id}")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                if (bg.drawableRes != null) {
                                    Image(
                                        painter = painterResource(id = bg.drawableRes),
                                        contentDescription = stringResource(bg.titleRes),
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(20.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .border(1.dp, Color.White.copy(alpha = 0.4f), RoundedCornerShape(4.dp))
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                }
                                Text(
                                    text = stringResource(bg.titleRes),
                                    fontSize = 11.sp,
                                    color = if (isSelected) AppColors.Accent else Color.White,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Category Filter Pills (Cabinets, Drawers, Appliances, Corners)
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                item {
                    FilterChip(
                        selected = showAllCategories && !showCornersOnly && !showDrawersOnly,
                        onClick = {
                            showAllCategories = true
                            showCornersOnly = false
                            showDrawersOnly = false
                        },
                        label = { Text(stringResource(R.string.cat_filter_all_fmt, allUnits.size), fontSize = 12.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = AppColors.AccentDark,
                            selectedLabelColor = Color.White,
                            containerColor = AppColors.Surface,
                            labelColor = AppColors.TextSecondary
                        )
                    )
                }
                item {
                    FilterChip(
                        selected = showDrawersOnly,
                        onClick = {
                            showDrawersOnly = !showDrawersOnly
                            if (showDrawersOnly) {
                                showAllCategories = false
                                showCornersOnly = false
                            }
                        },
                        label = { Text(stringResource(R.string.cat_filter_drawers_fmt, drawerCount), fontSize = 12.sp, fontWeight = FontWeight.Bold) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = AppColors.Success,
                            selectedLabelColor = Color.White,
                            containerColor = AppColors.Surface,
                            labelColor = AppColors.SuccessLight
                        ),
                        modifier = Modifier.testTag("catalog_filter_drawers")
                    )
                }
                item {
                    FilterChip(
                        selected = showCornersOnly,
                        onClick = {
                            showCornersOnly = !showCornersOnly
                            if (showCornersOnly) {
                                showAllCategories = false
                                showDrawersOnly = false
                            }
                        },
                        label = { Text(stringResource(R.string.cat_filter_corners_fmt, cornerCount), fontSize = 12.sp, fontWeight = FontWeight.Bold) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = AppColors.WarningDark,
                            selectedLabelColor = Color.White,
                            containerColor = AppColors.Surface,
                            labelColor = AppColors.WarningLight
                        ),
                        modifier = Modifier.testTag("catalog_filter_corners")
                    )
                }
                items(ElementCategory.values(), key = { it }) { cat ->
                    val count = allUnits.count { it.category == cat }
                    FilterChip(
                        selected = !showAllCategories && !showCornersOnly && !showDrawersOnly && activeCategory == cat,
                        onClick = {
                            showAllCategories = false
                            showCornersOnly = false
                            showDrawersOnly = false
                            activeCategory = cat
                        },
                        label = { Text(stringResource(R.string.cat_filter_cat_fmt, stringResource(cat.displayNameRes), count), fontSize = 12.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = AppColors.AccentDark,
                            selectedLabelColor = Color.White,
                            containerColor = AppColors.Surface,
                            labelColor = AppColors.TextSecondary
                        )
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Filtered Items List
            val filteredItems = remember(activeCategory, showAllCategories, showCornersOnly, showDrawersOnly, searchQuery) {
                allUnits.filter { unit ->
                    val matchesCategory = when {
                        showDrawersOnly -> unit.code.contains("drawer")
                        showCornersOnly -> unit.isCornerUnit
                        showAllCategories || searchQuery.isNotBlank() -> true
                        else -> unit.category == activeCategory
                    }
                    val matchesSearch = searchQuery.isBlank() ||
                            (localizedTitles[unit] ?: unit.title).contains(searchQuery, ignoreCase = true) ||
                            unit.code.contains(searchQuery, ignoreCase = true) ||
                            unit.defaultDimensions.x.toInt().toString().contains(searchQuery)
                    matchesCategory && matchesSearch
                }
            }

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 440.dp)
            ) {
                items(filteredItems, key = { it.code }) { item ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = AppColors.Surface,
                        border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.SurfaceVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onSelectType(item)
                                onDismiss()
                            }
                            .testTag("catalog_item_${item.code}")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Visual architectural preview thumbnail with photorealistic material background
                            val unitPriceUsd = remember(item) { KitchenCostCalculator.calculateUnitPriceForType(item) }
                            Box(
                                modifier = Modifier
                                    .size(58.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(AppColors.Background)
                            ) {
                                selectedTextureBg.drawableRes?.let { resId ->
                                    Image(
                                        painter = painterResource(id = resId),
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .alpha(0.42f)
                                    )
                                }
                                CabinetPreviewThumbnail(
                                    type = item,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }

                            Spacer(modifier = Modifier.width(12.dp))

                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = localizedTitles[item] ?: item.title,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 14.sp,
                                        color = Color.White,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = AppColors.SuccessDeep,
                                        border = BorderStroke(1.dp, AppColors.Success)
                                    ) {
                                        Text(
                                            text = RegionCurrency.formatCost(unitPriceUsd, region),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = AppColors.SuccessLight,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(3.dp))
                                Text(
                                    text = stringResource(R.string.cat_dims_fmt, item.defaultDimensions.x.toInt(), item.defaultDimensions.y.toInt(), item.defaultDimensions.z.toInt()),
                                    fontSize = 12.sp,
                                    color = AppColors.Accent
                                )
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (item.defaultElevationY > 0f) {
                                        Text(
                                            text = stringResource(R.string.cat_install_height_fmt, item.defaultElevationY.toInt()),
                                            fontSize = 11.sp,
                                            color = AppColors.WarningLight
                                        )
                                    } else {
                                        Text(
                                            text = stringResource(R.string.cat_floor_mount),
                                            fontSize = 11.sp,
                                            color = AppColors.TextSecondary
                                        )
                                    }
                                }
                            }

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (onSelectForDragPlacement != null) {
                                    OutlinedButton(
                                        onClick = {
                                            onSelectForDragPlacement(item)
                                            onDismiss()
                                        },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                        border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.Warning),
                                        modifier = Modifier
                                            .height(34.dp)
                                            .testTag("catalog_drag_place_${item.code}")
                                    ) {
                                        Icon(
                                            Icons.Default.TouchApp,
                                            contentDescription = stringResource(R.string.cat_drag_cd),
                                            tint = AppColors.Warning,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(modifier = Modifier.width(3.dp))
                                        Text(
                                            text = stringResource(R.string.cat_drag_place),
                                            fontSize = 10.sp,
                                            color = AppColors.WarningLight,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }

                                FilledIconButton(
                                    onClick = {
                                        onSelectType(item)
                                        onDismiss()
                                    },
                                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = AppColors.AccentDark)
                                ) {
                                    Icon(Icons.Default.Add, contentDescription = stringResource(R.string.cat_add))
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

/**
 * Public 3D Isometric + Architectural Elevation Thumbnail for any [KitchenElementType].
 * Renders realistic 3D top/side depth faces, marble/granite countertops, recessed toe-kicks,
 * doors, drawers, handles, sink & faucet, cooktop burners & hood, refrigerator splits,
 * oven windows, and glowing warm LED vitrines across all menus and drag-and-drop cards.
 */
@Composable
fun CabinetPreviewThumbnail(
    type: KitchenElementType,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val isoX = (w * 0.12f).coerceIn(3f, 8f)
        val isoY = (h * 0.10f).coerceIn(3f, 7f)

        // Aspect-aware bounding box inside the thumbnail
        val isTall = type.category == ElementCategory.TALL_UNIT || type == KitchenElementType.REFRIGERATOR_FROST
        val isWallOrBridge = type.category == ElementCategory.WALL_CABINET || type.category == ElementCategory.BRIDGE_CABINET
        val isWide = type.defaultDimensions.x >= 1100f

        val padX = if (isWide) w * 0.10f else if (isTall) w * 0.22f else w * 0.15f
        val topPad = if (isTall) h * 0.14f else if (isWallOrBridge) h * 0.18f else h * 0.22f
        val bottomPad = if (isWallOrBridge) h * 0.20f else h * 0.10f

        val frontLeft = padX
        val frontRight = (w - padX - isoX).coerceAtLeast(frontLeft + 12f)
        val frontTop = topPad + isoY
        val frontBottom = (h - bottomPad).coerceAtLeast(frontTop + 14f)
        val boxW = frontRight - frontLeft
        val boxH = frontBottom - frontTop

        val hasToeKick = type.defaultElevationY == 0f && type.category != ElementCategory.APPLIANCE
        val toeKickH = if (hasToeKick) (boxH * 0.11f).coerceIn(2.5f, 5.5f) else 0f
        val carcassBottom = frontBottom - toeKickH
        val carcassH = (carcassBottom - frontTop).coerceAtLeast(10f)

        val bodyColor = when {
            type == KitchenElementType.REFRIGERATOR_FROST ||
                type == KitchenElementType.REFRIGERATOR_FRENCH_DOOR ||
                type == KitchenElementType.DISHWASHER_INTEGRATED ||
                type == KitchenElementType.WASHING_MACHINE_FRONT -> AppColors.TextSecondary
            type == KitchenElementType.COOKTOP_INDUCTION ||
                type == KitchenElementType.COOKTOP_GAS_90 ||
                type == KitchenElementType.RANGE_HOOD_BOX -> AppColors.Disabled
            type.category == ElementCategory.BRIDGE_CABINET -> AppColors.SurfaceVariant
            type.category == ElementCategory.TALL_UNIT -> Color(0xFFB48A5A)
            type.category == ElementCategory.ISLAND_AND_SURFACE -> AppColors.Surface
            else -> Color(0xFFC8A165)
        }
        val topDepthColor = Color(
            red = (bodyColor.red * 1.16f).coerceIn(0f, 1f),
            green = (bodyColor.green * 1.16f).coerceIn(0f, 1f),
            blue = (bodyColor.blue * 1.16f).coerceIn(0f, 1f),
            alpha = 0.95f
        )
        val sideDepthColor = Color(
            red = (bodyColor.red * 0.72f).coerceIn(0f, 1f),
            green = (bodyColor.green * 0.72f).coerceIn(0f, 1f),
            blue = (bodyColor.blue * 0.72f).coerceIn(0f, 1f),
            alpha = 0.95f
        )

        // 1. Recessed Toe-Kick (وزرة الألمنيوم السفلية)
        if (hasToeKick) {
            drawRect(
                color = AppColors.BackgroundDeep,
                topLeft = Offset(frontLeft + 2f, carcassBottom),
                size = Size((boxW - 4f).coerceAtLeast(4f), toeKickH)
            )
        }

        // 2. 3D Isometric Top Face
        val topFacePath = Path().apply {
            moveTo(frontLeft, frontTop)
            lineTo(frontLeft + isoX, frontTop - isoY)
            lineTo(frontRight + isoX, frontTop - isoY)
            lineTo(frontRight, frontTop)
            close()
        }
        val isCountertopUnit = type.category == ElementCategory.BASE_CABINET || type.category == ElementCategory.ISLAND_AND_SURFACE
        drawPath(
            path = topFacePath,
            color = if (isCountertopUnit) AppColors.TextBright else topDepthColor
        )
        drawPath(
            path = topFacePath,
            color = AppColors.Disabled,
            style = Stroke(width = 1f)
        )

        // 3. 3D Isometric Right Side Depth Face
        val sideFacePath = Path().apply {
            moveTo(frontRight, frontTop)
            lineTo(frontRight + isoX, frontTop - isoY)
            lineTo(frontRight + isoX, carcassBottom - isoY * 0.6f)
            lineTo(frontRight, carcassBottom)
            close()
        }
        drawPath(path = sideFacePath, color = sideDepthColor)
        drawPath(path = sideFacePath, color = AppColors.SurfaceVariant, style = Stroke(width = 1f))

        // 4. Front Elevation Carcass Face
        drawRoundRect(
            color = bodyColor,
            topLeft = Offset(frontLeft, frontTop),
            size = Size(boxW, carcassH),
            cornerRadius = CornerRadius(2.5f, 2.5f)
        )
        drawRoundRect(
            color = AppColors.TextSecondary,
            topLeft = Offset(frontLeft, frontTop),
            size = Size(boxW, carcassH),
            cornerRadius = CornerRadius(2.5f, 2.5f),
            style = Stroke(width = 1.3f)
        )

        // Countertop slab lip for base cabinets & islands
        if (isCountertopUnit) {
            drawLine(
                color = AppColors.TextPrimary,
                start = Offset(frontLeft - 1.5f, frontTop + 1f),
                end = Offset(frontRight + 1.5f, frontTop + 1f),
                strokeWidth = 2.8f
            )
        }

        // 5. Type-Specific Architectural Details
        when {
            type == KitchenElementType.BASE_SINK_UNIT || type == KitchenElementType.BASE_SINK_VENTED_100 -> {
                // Stainless sink basin on top + arched chrome faucet + 2 doors
                val midX = frontLeft + boxW * 0.5f
                drawLine(AppColors.Surface, Offset(midX, frontTop + 2f), Offset(midX, carcassBottom), strokeWidth = 1.4f)
                // Handles
                drawLine(AppColors.TextBright, Offset(midX - 4f, frontTop + carcassH * 0.25f), Offset(midX - 4f, frontTop + carcassH * 0.48f), strokeWidth = 1.6f)
                drawLine(AppColors.TextBright, Offset(midX + 4f, frontTop + carcassH * 0.25f), Offset(midX + 4f, frontTop + carcassH * 0.48f), strokeWidth = 1.6f)
                // Faucet arch above countertop
                val faucetX = midX + isoX * 0.4f
                val faucetBaseY = frontTop - isoY * 0.4f
                drawLine(AppColors.Accent, Offset(faucetX, faucetBaseY), Offset(faucetX, faucetBaseY - 7f), strokeWidth = 2f)
                drawLine(AppColors.Accent, Offset(faucetX, faucetBaseY - 7f), Offset(faucetX + 5f, faucetBaseY - 4f), strokeWidth = 1.8f)
            }
            type == KitchenElementType.COOKTOP_INDUCTION || type == KitchenElementType.COOKTOP_GAS_90 || type == KitchenElementType.RANGE_HOOD_BOX -> {
                // Range hood chimney + canopy + 4 glowing red/orange induction rings on top
                val midX = frontLeft + boxW * 0.5f
                drawRect(
                    color = AppColors.BackgroundDeep,
                    topLeft = Offset(frontLeft + 3f, frontTop + carcassH * 0.22f),
                    size = Size((boxW - 6f).coerceAtLeast(4f), carcassH * 0.55f)
                )
                // Red burner indicators along top
                drawCircle(AppColors.Error, radius = 2.2f, center = Offset(frontLeft + boxW * 0.32f, frontTop - isoY * 0.45f))
                drawCircle(AppColors.Error, radius = 2.2f, center = Offset(frontLeft + boxW * 0.68f, frontTop - isoY * 0.45f))
                // Hood bar above
                drawLine(AppColors.TextSecondary, Offset(midX, frontTop - isoY - 5f), Offset(midX, frontTop - isoY), strokeWidth = 3.5f)
            }
            type == KitchenElementType.REFRIGERATOR_FROST || type == KitchenElementType.REFRIGERATOR_FRENCH_DOOR -> {
                // Side-by-side double doors + water/ice dispenser pocket
                val splitX = frontLeft + boxW * 0.44f
                drawLine(AppColors.Surface, Offset(splitX, frontTop), Offset(splitX, carcassBottom), strokeWidth = 1.6f)
                // Ice dispenser
                drawRect(
                    color = AppColors.Background,
                    topLeft = Offset(frontLeft + 3f, frontTop + carcassH * 0.26f),
                    size = Size((splitX - frontLeft - 6f).coerceAtLeast(3f), carcassH * 0.20f)
                )
                // Long vertical handles
                drawLine(AppColors.TextBright, Offset(splitX - 2.5f, frontTop + carcassH * 0.15f), Offset(splitX - 2.5f, frontTop + carcassH * 0.78f), strokeWidth = 1.5f)
                drawLine(AppColors.TextBright, Offset(splitX + 2.5f, frontTop + carcassH * 0.15f), Offset(splitX + 2.5f, frontTop + carcassH * 0.78f), strokeWidth = 1.5f)
            }
            type == KitchenElementType.DISHWASHER_INTEGRATED || type == KitchenElementType.WASHING_MACHINE_FRONT -> {
                // Top digital control strip + recessed handle
                val ctrlH = (carcassH * 0.18f).coerceAtLeast(3f)
                drawRect(
                    color = AppColors.Background,
                    topLeft = Offset(frontLeft + 2f, frontTop + 2f),
                    size = Size((boxW - 4f).coerceAtLeast(4f), ctrlH)
                )
                drawCircle(AppColors.Accent, radius = 1.6f, center = Offset(frontRight - 5f, frontTop + 2f + ctrlH * 0.5f))
                drawLine(
                    color = AppColors.TextBright,
                    start = Offset(frontLeft + boxW * 0.25f, frontTop + ctrlH + 4f),
                    end = Offset(frontLeft + boxW * 0.75f, frontTop + ctrlH + 4f),
                    strokeWidth = 1.8f
                )
            }
            type.code.contains("vitrine") || type.code.contains("glass") -> {
                // Dark smoked glass panel + glowing vertical warm LED strip + shelves
                drawRect(
                    color = AppColors.Background,
                    topLeft = Offset(frontLeft + 3f, frontTop + 3f),
                    size = Size((boxW - 6f).coerceAtLeast(4f), (carcassH - 6f).coerceAtLeast(4f))
                )
                drawLine(
                    color = AppColors.Yellow,
                    start = Offset(frontLeft + 5f, frontTop + 4f),
                    end = Offset(frontLeft + 5f, carcassBottom - 4f),
                    strokeWidth = 2.2f
                )
                drawLine(
                    color = AppColors.Yellow,
                    start = Offset(frontRight - 5f, frontTop + 4f),
                    end = Offset(frontRight - 5f, carcassBottom - 4f),
                    strokeWidth = 2.2f
                )
                for (i in 1..3) {
                    val sy = frontTop + (carcassH / 4f) * i
                    drawLine(AppColors.WarningPale.copy(alpha = 0.6f), Offset(frontLeft + 4f, sy), Offset(frontRight - 4f, sy), strokeWidth = 1.2f)
                }
            }
            type.code.contains("niche") || type.code.contains("peninsula_lit") -> {
                val count = if (type.code.contains("peninsula")) 2 else 3
                val step = carcassH / count
                for (i in 0 until count) {
                    val ny = frontTop + i * step + 2f
                    drawRect(
                        color = AppColors.Surface,
                        topLeft = Offset(frontLeft + 3f, ny),
                        size = Size((boxW - 6f).coerceAtLeast(4f), (step - 4f).coerceAtLeast(2f))
                    )
                    drawLine(
                        color = AppColors.Yellow,
                        start = Offset(frontLeft + 5f, ny + 1.5f),
                        end = Offset(frontRight - 5f, ny + 1.5f),
                        strokeWidth = 1.8f
                    )
                }
            }
            type.code.contains("4_drawers") -> {
                val step = carcassH / 4f
                for (i in 1..3) {
                    drawLine(AppColors.Surface, Offset(frontLeft, frontTop + step * i), Offset(frontRight, frontTop + step * i), strokeWidth = 1.4f)
                }
                for (i in 0..3) {
                    val cy = frontTop + step * (i + 0.5f)
                    drawLine(AppColors.Background, Offset(frontLeft + boxW * 0.32f, cy), Offset(frontLeft + boxW * 0.68f, cy), strokeWidth = 1.8f)
                }
            }
            type.code.contains("drawers") || type.category == ElementCategory.ISLAND_AND_SURFACE -> {
                val step = carcassH / 3f
                for (i in 1..2) {
                    drawLine(AppColors.Surface, Offset(frontLeft, frontTop + step * i), Offset(frontRight, frontTop + step * i), strokeWidth = 1.4f)
                }
                for (i in 0..2) {
                    val cy = frontTop + step * (i + 0.5f)
                    drawLine(AppColors.Background, Offset(frontLeft + boxW * 0.32f, cy), Offset(frontLeft + boxW * 0.68f, cy), strokeWidth = 1.8f)
                }
            }
            type.code.contains("oven") -> {
                drawRect(
                    color = AppColors.BackgroundDeep,
                    topLeft = Offset(frontLeft + 3f, frontTop + carcassH * 0.30f),
                    size = Size((boxW - 6f).coerceAtLeast(4f), carcassH * 0.42f)
                )
                drawLine(AppColors.TextBright, Offset(frontLeft + 5f, frontTop + carcassH * 0.35f), Offset(frontRight - 5f, frontTop + carcassH * 0.35f), strokeWidth = 1.8f)
                drawLine(AppColors.Warning, Offset(frontLeft + 6f, frontTop + carcassH * 0.52f), Offset(frontRight - 6f, frontTop + carcassH * 0.52f), strokeWidth = 1.4f)
            }
            type.code.contains("corner") -> {
                // L-Corner vertical crease + two angled doors
                val midX = frontLeft + boxW * 0.5f
                drawLine(AppColors.Background, Offset(midX, frontTop), Offset(midX, carcassBottom), strokeWidth = 2f)
                drawLine(AppColors.Accent, Offset(frontLeft, frontTop), Offset(midX, frontTop + 4f), strokeWidth = 1.8f)
            }
            type.code.contains("triple") || type.code.contains("120") -> {
                val third = boxW / 3f
                drawLine(AppColors.Surface, Offset(frontLeft + third, frontTop), Offset(frontLeft + third, carcassBottom), strokeWidth = 1.4f)
                drawLine(AppColors.Surface, Offset(frontLeft + third * 2, frontTop), Offset(frontLeft + third * 2, carcassBottom), strokeWidth = 1.4f)
            }
            type.code.contains("double") || type.code.contains("80") || type.code.contains("90") -> {
                val midX = frontLeft + boxW * 0.5f
                drawLine(AppColors.Surface, Offset(midX, frontTop), Offset(midX, carcassBottom), strokeWidth = 1.4f)
                val hY1 = if (isWallOrBridge) carcassBottom - carcassH * 0.35f else frontTop + carcassH * 0.22f
                val hY2 = if (isWallOrBridge) carcassBottom - carcassH * 0.12f else frontTop + carcassH * 0.45f
                drawLine(AppColors.Background, Offset(midX - 3.5f, hY1), Offset(midX - 3.5f, hY2), strokeWidth = 1.6f)
                drawLine(AppColors.Background, Offset(midX + 3.5f, hY1), Offset(midX + 3.5f, hY2), strokeWidth = 1.6f)
            }
            else -> {
                // Single door handle
                val handleX = frontRight - 4.5f
                val hY1 = if (isWallOrBridge) carcassBottom - carcassH * 0.35f else frontTop + carcassH * 0.22f
                val hY2 = if (isWallOrBridge) carcassBottom - carcassH * 0.12f else frontTop + carcassH * 0.48f
                drawLine(AppColors.Background, Offset(handleX, hY1), Offset(handleX, hY2), strokeWidth = 1.8f)
            }
        }

        // Under-cabinet warm LED strip glow for Wall cabinets
        if (type.category == ElementCategory.WALL_CABINET) {
            drawLine(
                color = AppColors.Yellow,
                start = Offset(frontLeft + 2f, carcassBottom + 2f),
                end = Offset(frontRight - 2f, carcassBottom + 2f),
                strokeWidth = 2.8f
            )
        }
    }
}

