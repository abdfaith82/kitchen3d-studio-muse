package com.example.presentation.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.i18n.KitchenRegion
import com.example.core.i18n.RegionCurrency
import com.example.domain.model.InternalAccessoryType
import com.example.domain.model.KitchenElement
import com.example.domain.model.SmartAccessoryMatcher

@Composable
internal fun SmartAccessoriesDialogContent(
    elements: List<KitchenElement>,
    region: KitchenRegion = KitchenRegion.MENA_GULF,
    enabledAccessoryIds: Set<String>,
    onToggleAccessory: (String) -> Unit,
    onEnableAllCompatible: () -> Unit,
    onOpenBomDialog: () -> Unit,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    val matchedItems = SmartAccessoryMatcher.matchAccessoriesForElements(elements, enabledAccessoryIds)
    val totalAccessoriesCost = matchedItems.sumOf { it.totalCostUsd.toDouble() }.toFloat()
    val totalLinkedUnits = matchedItems.sumOf { it.quantity }

    Column(modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)) {
            Text(
                        text = "ترتبط تلقائياً بالخزائن المتوافقة وتحدّث جدول الكميات (BOM) والتكلفة",
                        fontSize = 11.sp,
                        color = AppColors.TextSecondary
                    )
                    Spacer(modifier = Modifier.height(8.dp))

                Spacer(modifier = Modifier.height(10.dp))

                // Summary Bar
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = AppColors.Surface,
                    border = BorderStroke(1.dp, AppColors.Warning.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "إجمالي القطع المرتبطة بالخزائن الحالية: $totalLinkedUnits طقم",
                                color = AppColors.WarningPale,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            )
                            Text(
                                text = "إجمالي تكلفة الإكسسوارات في BOM: " +
                                    RegionCurrency.formatCost(totalAccessoriesCost, region),
                                color = AppColors.SuccessLight,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        TextButton(
                            onClick = onEnableAllCompatible,
                            modifier = Modifier.testTag("enable_all_accessories_button")
                        ) {
                            Text("تفعيل الكل تلقائياً", color = AppColors.Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(InternalAccessoryType.entries, key = { it }) { accessory ->
                        val isEnabled = accessory.id in enabledAccessoryIds
                        val compatibleUnits = elements.filter { it.type in accessory.compatibleTypes }
                        val isCompatibleWithCurrentLayout = compatibleUnits.isNotEmpty()

                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isEnabled && isCompatibleWithCurrentLayout) {
                                AppColors.Surface
                            } else {
                                AppColors.Background
                            },
                            border = BorderStroke(
                                width = 1.dp,
                                color = when {
                                    isEnabled && isCompatibleWithCurrentLayout -> AppColors.Warning
                                    isCompatibleWithCurrentLayout -> AppColors.SurfaceVariant
                                    else -> AppColors.Surface
                                }
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onToggleAccessory(accessory.id) }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Checkbox(
                                    checked = isEnabled,
                                    onCheckedChange = { onToggleAccessory(accessory.id) },
                                    colors = CheckboxDefaults.colors(
                                        checkedColor = AppColors.Warning,
                                        checkmarkColor = Color.Black
                                    )
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = stringResource(accessory.nameRes),
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.sp,
                                            color = Color.White
                                        )
                                        Surface(
                                            shape = RoundedCornerShape(4.dp),
                                            color = AppColors.SurfaceVariant
                                        ) {
                                            Text(
                                                text = accessory.code,
                                                color = AppColors.Accent,
                                                fontSize = 11.sp,
                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                    Text(
                                        text = stringResource(accessory.descriptionRes),
                                        fontSize = 10.sp,
                                        color = AppColors.TextSecondary
                                    )
                                    Text(
                                        text = stringResource(R.string.acc_size_spec_fmt, stringResource(accessory.dimensionsRes), stringResource(accessory.materialSpecRes)),
                                        fontSize = 11.sp,
                                        color = AppColors.TextSecondary
                                    )
                                    if (isCompatibleWithCurrentLayout) {
                                        Text(
                                            text = "✓ متوافق مع (${compatibleUnits.size}) وحدة في تصميمك: ${compatibleUnits.map { it.name }.distinct().joinToString("، ")}",
                                            fontSize = 10.sp,
                                            color = AppColors.SuccessLight,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    } else {
                                        val targetNames = accessory.compatibleTypes.joinToString(" / ") { ctx.getString(it.titleRes) }
                                        Text(
                                            text = "يتطلب إضافة وحدة من نوع: $targetNames",
                                            fontSize = 10.sp,
                                            color = AppColors.Warning
                                        )
                                    }
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = "${RegionCurrency.formatCost(accessory.unitPriceUsd, region)} / طقم",
                                        color = AppColors.WarningLight,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 11.sp
                                    )
                                    if (isEnabled && isCompatibleWithCurrentLayout) {
                                        Icon(
                                            imageVector = Icons.Default.CheckCircle,
                                            contentDescription = "مرتبط بـ BOM",
                                            tint = AppColors.Success,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = onOpenBomDialog,
                        colors = ButtonDefaults.buttonColors(containerColor = AppColors.AccentDark),
                        modifier = Modifier.testTag("accessories_view_bom_button")
                    ) {
                        Text("عرض جدول الكميات المحدّث (BOM)", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("close_accessories_dialog_button")
                    ) {
                        Text("تم / إغلاق", color = AppColors.Accent)
                    }
                }
            }
        
    
}
