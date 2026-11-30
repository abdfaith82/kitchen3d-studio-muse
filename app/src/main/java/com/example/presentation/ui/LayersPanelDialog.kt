package com.example.presentation.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.domain.model.LayerType
import com.example.domain.model.KitchenElement
import com.example.domain.model.KitchenGroup

@Composable
fun LayersPanelDialog(
    elements: List<KitchenElement>,
    groups: List<KitchenGroup>,
    selectedElementIds: Set<String>,
    hiddenLayers: Set<LayerType>,
    lockedLayers: Set<LayerType>,
    onSelectElement: (String, Boolean) -> Unit,
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
    onToggleMultiSelect: () -> Unit,
    onGroupSelected: () -> Unit,
    onUngroupSelected: () -> Unit,
    onToggleLayerVisibility: (LayerType) -> Unit,
    onToggleLayerLock: (LayerType) -> Unit,
    onDismiss: () -> Unit
) {
    DialogScaffold(
        title = stringResource(R.string.lay_title),
        icon = Icons.Default.Layers,
        onDismiss = onDismiss,
        testTag = "layers_panel_dialog",
        dismissOnClickOutside = true,
        imePadding = false
    ) {
        Column(modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)) {

                Spacer(modifier = Modifier.height(10.dp))

                // Multi-selection & Grouping Command Toolbar
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = AppColors.Surface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.lay_selected_fmt, selectedElementIds.size),
                                color = AppColors.Accent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )

                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(onClick = onSelectAll, modifier = Modifier.height(48.dp)) {
                                    Text(stringResource(R.string.lay_select_all), fontSize = 11.sp, color = AppColors.Accent)
                                }
                                TextButton(onClick = onClearSelection, modifier = Modifier.height(48.dp)) {
                                    Text(stringResource(R.string.lay_clear), fontSize = 11.sp, color = AppColors.TextSecondary)
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        // Group & Ungroup Action Buttons
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = onGroupSelected,
                                enabled = selectedElementIds.size >= 2,
                                colors = ButtonDefaults.buttonColors(containerColor = AppColors.AccentDark),
                                modifier = Modifier.weight(1f).testTag("group_selected_button")
                            ) {
                                Icon(Icons.Default.GroupWork, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(stringResource(R.string.lay_group), fontSize = 11.sp)
                            }

                            OutlinedButton(
                                onClick = onUngroupSelected,
                                enabled = elements.filter { it.id in selectedElementIds }.any { it.groupId != null },
                                modifier = Modifier.weight(1f).testTag("ungroup_selected_button")
                            ) {
                                Icon(Icons.Default.LayersClear, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(stringResource(R.string.lay_ungroup), fontSize = 11.sp)
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Layers Visibility & Lock Manager
                Text(stringResource(R.string.lay_manage), color = AppColors.TextSecondary, fontSize = 12.sp)
                Spacer(modifier = Modifier.height(6.dp))

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 160.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(LayerType.values(), key = { it }) { layer ->
                        val isHidden = layer in hiddenLayers
                        val isLocked = layer in lockedLayers
                        val elementCount = elements.count { it.layer == layer }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(AppColors.Surface, RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.lay_layer_fmt, layer.title, elementCount),
                                color = if (isHidden) AppColors.TextSecondary else Color.White,
                                fontSize = 12.sp
                            )

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = { onToggleLayerVisibility(layer) },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isHidden) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = stringResource(R.string.lay_visibility_cd),
                                        tint = if (isHidden) Color.Gray else AppColors.Accent,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                IconButton(
                                    onClick = { onToggleLayerLock(layer) },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isLocked) Icons.Default.Lock else Icons.Default.LockOpen,
                                        contentDescription = stringResource(R.string.lay_lock_cd),
                                        tint = if (isLocked) AppColors.Warning else Color.Gray,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Active Groups Section
                if (groups.isNotEmpty()) {
                    Text(stringResource(R.string.lay_groups_fmt, groups.size), color = AppColors.TextSecondary, fontSize = 12.sp)
                    Spacer(modifier = Modifier.height(4.dp))
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 100.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        items(groups, key = { it.id }) { grp ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(AppColors.Surface, RoundedCornerShape(6.dp))
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stringResource(R.string.lay_group_fmt, grp.name, grp.elementIds.size),
                                    color = AppColors.SuccessLight,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.align(Alignment.End)
                ) {
                    Text(stringResource(R.string.lay_done), color = AppColors.Accent)
                }
            }
        
    }
}
