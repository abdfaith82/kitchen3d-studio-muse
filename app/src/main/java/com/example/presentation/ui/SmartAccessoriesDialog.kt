package com.example.presentation.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.domain.model.InternalAccessoryType
import com.example.domain.model.KitchenElement
import com.example.domain.model.SmartAccessoryMatcher
import java.util.Locale

@Composable
fun SmartAccessoriesDialog(
    elements: List<KitchenElement>,
    enabledAccessoryIds: Set<String>,
    onToggleAccessory: (String) -> Unit,
    onEnableAllCompatible: () -> Unit,
    onOpenBomDialog: () -> Unit,
    onDismiss: () -> Unit
) {
    val matchedItems = SmartAccessoryMatcher.matchAccessoriesForElements(elements, enabledAccessoryIds)
    val totalAccessoriesCost = matchedItems.sumOf { it.totalCostUsd.toDouble() }.toFloat()
    val totalLinkedUnits = matchedItems.sumOf { it.quantity }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = AppColors.Background,
            tonalElevation = 14.dp,
            border = BorderStroke(1.dp, AppColors.Warning.copy(alpha = 0.6f)),
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .heightIn(max = 680.dp)
                .padding(4.dp)
                .testTag("smart_accessories_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Build,
                            contentDescription = "مكتبة الإكسسوارات الذكية",
                            tint = AppColors.WarningLight
                        )
                        Column {
                            Text(
                                text = "مكتبة الإكسسوارات الداخلية الذكية (Auto-BOM Link)",
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                color = Color.White
                            )
                            Text(
                                text = "ترتبط تلقائياً بالخزائن المتوافقة وتحدّث جدول الكميات (BOM) والتكلفة",
                                fontSize = 11.sp,
                                color = AppColors.TextSecondary
                            )
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "إغلاق", tint = AppColors.TextSecondary)
                    }
                }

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
                                text = String.format(Locale.US, "إجمالي تكلفة الإكسسوارات في BOM: $%.0f", totalAccessoriesCost),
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
                    items(InternalAccessoryType.entries) { accessory ->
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
                                            text = accessory.arabicName,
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
                                        text = accessory.descriptionAr,
                                        fontSize = 10.sp,
                                        color = AppColors.TextSecondary
                                    )
                                    Text(
                                        text = "المقاس: ${accessory.dimensionsMm} | المواصفة: ${accessory.materialSpecAr}",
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
                                        val targetNames = accessory.compatibleTypes.joinToString(" / ") { it.title }
                                        Text(
                                            text = "يتطلب إضافة وحدة من نوع: $targetNames",
                                            fontSize = 10.sp,
                                            color = AppColors.Warning
                                        )
                                    }
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = String.format(Locale.US, "$%.0f / طقم", accessory.unitPriceUsd),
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
    }
}
