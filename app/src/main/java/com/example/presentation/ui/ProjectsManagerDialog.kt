package com.example.presentation.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.local.entity.ProjectMetadataEntity
import com.example.presentation.viewmodel.KitchenEditorViewModel
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectsManagerDialog(
    viewModel: KitchenEditorViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val savedProjects by viewModel.savedProjects.collectAsStateWithLifecycle()

    var newProjectName by rememberSaveable { mutableStateOf("") }
    var projectToDeleteId by rememberSaveable { mutableStateOf<String?>(null) }
    var showNewBlankConfirmation by rememberSaveable { mutableStateOf(false) }

    val dateFormat = remember { SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.getDefault()) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.92f)
                .clip(RoundedCornerShape(20.dp))
                .border(1.dp, AppColors.SurfaceVariant, RoundedCornerShape(20.dp))
                .imePadding()
                .testTag("projects_manager_dialog"),
            color = AppColors.Background
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(20.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = AppColors.AccentDark.copy(alpha = 0.2f),
                            modifier = Modifier.size(44.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Default.FolderSpecial,
                                    contentDescription = null,
                                    tint = AppColors.Accent,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                        // v1.12 — the title Column had no weight, so on narrow
                        // phones the long title squeezed the close button off-screen.
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.projects_title),
                                fontWeight = FontWeight.Bold,
                                fontSize = 17.sp,
                                color = Color.White
                            )
                            Text(
                                text = stringResource(R.string.projects_subtitle),
                                fontSize = 11.sp,
                                color = AppColors.TextSecondary
                            )
                        }
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("close_projects_manager_btn")
                    ) {
                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.common_close), tint = Color.White)
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Scrollable Content
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Section 1: Current Active Project
                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = AppColors.Surface),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, AppColors.AccentDark.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = AppColors.Success.copy(alpha = 0.2f)
                                        ) {
                                            Text(
                                                text = stringResource(R.string.projects_active),
                                                color = AppColors.SuccessLight,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                            )
                                        }
                                        Text(
                                            text = uiState.project.name,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 16.sp,
                                            color = Color.White
                                        )
                                    }

                                    // Quick Export JSON Button
                                    Button(
                                        onClick = {
                                            viewModel.exportAndShareProjectJson(
                                                context,
                                                onFailure = { msg -> Toast.makeText(context, msg, Toast.LENGTH_LONG).show() }
                                            )
                                            Toast.makeText(context, context.getString(R.string.projects_exporting_json), Toast.LENGTH_SHORT).show()
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = AppColors.AccentDark),
                                        shape = RoundedCornerShape(8.dp),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                        modifier = Modifier.testTag("export_current_json_btn")
                                    ) {
                                        Icon(
                                            Icons.Default.Share,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                            tint = Color.White
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(stringResource(R.string.projects_export_json), fontSize = 12.sp, color = Color.White)
                                    }
                                }

                                Spacer(modifier = Modifier.height(10.dp))

                                // Dimensions and stats chips
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = AppColors.SurfaceVariant,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(8.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally
                                        ) {
                                            Text(stringResource(R.string.projects_room_dims_label), fontSize = 10.sp, color = AppColors.TextSecondary)
                                            Text(
                                                stringResource(R.string.projects_room_dims_m, (uiState.project.room.widthMm / 1000f), (uiState.project.room.depthMm / 1000f), (uiState.project.room.heightMm / 1000f)),
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = Color.White
                                            )
                                        }
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = AppColors.SurfaceVariant,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(8.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally
                                        ) {
                                            Text(stringResource(R.string.projects_elements_label), fontSize = 10.sp, color = AppColors.TextSecondary)
                                            Text(
                                                stringResource(R.string.projects_elements_count, uiState.project.elements.size),
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = AppColors.Accent
                                            )
                                        }
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = AppColors.SurfaceVariant,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(8.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally
                                        ) {
                                            Text(stringResource(R.string.projects_autosave_label), fontSize = 10.sp, color = AppColors.TextSecondary)
                                            Text(
                                                if (uiState.autoSaveState.status == com.example.data.local.autosave.AutoSaveStatus.SAVING) stringResource(R.string.projects_saving) else stringResource(R.string.projects_saved_local),
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = AppColors.SuccessLight
                                            )
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(14.dp))

                                // Save As New Project
                                Text(
                                    text = stringResource(R.string.projects_save_as_hint),
                                    fontSize = 12.sp,
                                    color = AppColors.TextSecondary
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedTextField(
                                        value = newProjectName,
                                        onValueChange = { newProjectName = it },
                                        placeholder = { Text(stringResource(R.string.projects_name_hint), color = AppColors.TextSecondary, fontSize = 13.sp) },
                                        singleLine = true,
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("new_project_name_field"),
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedBorderColor = AppColors.AccentDark,
                                            unfocusedBorderColor = AppColors.Disabled,
                                            focusedTextColor = Color.White,
                                            unfocusedTextColor = Color.White
                                        ),
                                        shape = RoundedCornerShape(10.dp)
                                    )

                                    Button(
                                        onClick = {
                                            val name = if (newProjectName.isNotBlank()) newProjectName else context.getString(R.string.projects_default_name, dateFormat.format(Date()))
                                            viewModel.saveCurrentProjectAs(name)
                                            newProjectName = ""
                                            Toast.makeText(context, context.getString(R.string.projects_saved_toast, name), Toast.LENGTH_SHORT).show()
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = AppColors.Success),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .height(52.dp)
                                            .testTag("save_as_new_project_btn")
                                    ) {
                                        Icon(Icons.Default.Save, contentDescription = null, tint = Color.White)
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(stringResource(R.string.projects_save_as), fontWeight = FontWeight.Bold, color = Color.White)
                                    }
                                }

                                Spacer(modifier = Modifier.height(10.dp))

                                // Actions row: New Project & Trigger Checkpoint
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = { showNewBlankConfirmation = true },
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = AppColors.Warning),
                                        border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.Warning),
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("create_new_blank_project_btn")
                                    ) {
                                        Icon(Icons.Default.AddBox, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(stringResource(R.string.projects_new_blank), fontSize = 12.sp)
                                    }

                                    OutlinedButton(
                                        onClick = {
                                            viewModel.triggerImmediateAutoSave()
                                            Toast.makeText(context, context.getString(R.string.projects_snapshot_toast), Toast.LENGTH_SHORT).show()
                                        },
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = AppColors.Accent),
                                        border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.Accent),
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("save_checkpoint_btn")
                                    ) {
                                        Icon(Icons.Default.BookmarkAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(stringResource(R.string.projects_save_checkpoint), fontSize = 12.sp)
                                    }
                                }

                                Spacer(modifier = Modifier.height(10.dp))

                                // Save to Firestore Cloud Button
                                Button(
                                    onClick = {
                                        val title = newProjectName.takeIf { it.isNotBlank() } ?: uiState.project.name
                                        viewModel.saveCurrentDesignToFirestore(title)
                                    },
                                    enabled = !uiState.isCloudSyncing,
                                    colors = ButtonDefaults.buttonColors(containerColor = AppColors.AccentDark),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(46.dp)
                                        .testTag("save_to_firestore_cloud_btn")
                                ) {
                                    Icon(Icons.Default.CloudUpload, contentDescription = null, tint = Color.White)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = if (uiState.isCloudSyncing)
                                            stringResource(R.string.projects_syncing)
                                        else
                                            stringResource(R.string.projects_save_cloud, String.format(Locale.US, "$%.0f", uiState.costDistribution.totalCostUsd)),
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp,
                                        color = Color.White
                                    )
                                }

                                uiState.cloudSyncStatusMessage?.let { msg ->
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = AppColors.SuccessDeep.copy(alpha = 0.45f),
                                        border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.Success),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = msg,
                                            color = AppColors.SuccessPale,
                                            fontSize = 11.sp,
                                            modifier = Modifier.padding(8.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Section 1B: Firestore Cloud Designs List (تصاميم الحساب السحابية في Firestore)
                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF131D31)),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, AppColors.Accent.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.CloudDone,
                                            contentDescription = null,
                                            tint = AppColors.Accent,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Column {
                                            Text(
                                                text = stringResource(R.string.projects_cloud_designs, uiState.cloudDesigns.size),
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 14.sp,
                                                color = Color.White
                                            )
                                            Text(
                                                text = stringResource(R.string.projects_account, uiState.currentUserEmail ?: uiState.currentUserDisplayName ?: stringResource(R.string.projects_account_connected), uiState.cloudComponents.size),
                                                fontSize = 10.sp,
                                                color = AppColors.TextSecondary
                                            )
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(8.dp))

                                if (uiState.cloudDesigns.isEmpty()) {
                                    Text(
                                        text = stringResource(R.string.projects_no_cloud_designs),
                                        fontSize = 11.sp,
                                        color = AppColors.TextSecondary
                                    )
                                } else {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        uiState.cloudDesigns.forEach { cloudDesign ->
                                            Surface(
                                                shape = RoundedCornerShape(10.dp),
                                                color = AppColors.Surface,
                                                border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.SurfaceVariant),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .testTag("cloud_design_item_${cloudDesign.id}")
                                            ) {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(10.dp),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(
                                                            text = cloudDesign.title,
                                                            fontWeight = FontWeight.Bold,
                                                            fontSize = 13.sp,
                                                            color = Color.White
                                                        )
                                                        Text(
                                                            text = String.format(
                                                                Locale.US,
                                                                stringResource(R.string.projects_cloud_design_dims),
                                                                cloudDesign.roomWidthCm,
                                                                cloudDesign.roomDepthCm,
                                                                cloudDesign.elementCount,
                                                                cloudDesign.totalCostUsd
                                                            ),
                                                            fontSize = 11.sp,
                                                            color = AppColors.SuccessLight
                                                        )
                                                    }
                                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                        IconButton(
                                                            onClick = { viewModel.deleteCloudDesignFromFirestore(cloudDesign.id) },
                                                            modifier = Modifier.size(34.dp)
                                                        ) {
                                                            Icon(
                                                                Icons.Default.Delete,
                                                                contentDescription = stringResource(R.string.projects_delete_cloud_desc),
                                                                tint = AppColors.Error,
                                                                modifier = Modifier.size(18.dp)
                                                            )
                                                        }
                                                        Button(
                                                            onClick = {
                                                                viewModel.loadDesignFromFirestore(cloudDesign)
                                                                Toast.makeText(
                                                                    context,
                                                                    context.getString(R.string.projects_restored_toast, cloudDesign.title),
                                                                    Toast.LENGTH_SHORT
                                                                ).show()
                                                            },
                                                            colors = ButtonDefaults.buttonColors(containerColor = AppColors.AccentDark),
                                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                            modifier = Modifier.height(34.dp)
                                                        ) {
                                                            Text(stringResource(R.string.projects_restore_edit), fontSize = 11.sp, color = Color.White)
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Section 2: Saved Projects List Header
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Default.Storage, contentDescription = null, tint = AppColors.Accent, modifier = Modifier.size(20.dp))
                                Text(
                                    text = stringResource(R.string.projects_local_projects, savedProjects.size),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp,
                                    color = Color.White
                                )
                            }
                            Text(
                                text = stringResource(R.string.projects_stored_room),
                                fontSize = 11.sp,
                                color = AppColors.TextSecondary
                            )
                        }
                    }

                    // Section 3: Saved Projects Items
                    if (savedProjects.isEmpty()) {
                        item {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = AppColors.Surface.copy(alpha = 0.5f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 12.dp)
                            ) {
                                Column(
                                    modifier = Modifier.padding(24.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Icon(Icons.Default.CloudQueue, contentDescription = null, tint = AppColors.Border, modifier = Modifier.size(40.dp))
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(stringResource(R.string.projects_no_local), color = AppColors.TextSecondary, fontSize = 14.sp)
                                    Text(stringResource(R.string.projects_no_local_hint), color = AppColors.TextSecondary, fontSize = 11.sp)
                                }
                            }
                        }
                    } else {
                        items(savedProjects, key = { it.id }) { projectMeta ->
                            val isCurrentlyActive = projectMeta.id == uiState.project.id
                            SavedProjectCard(
                                projectMeta = projectMeta,
                                isCurrentlyActive = isCurrentlyActive,
                                formattedDate = dateFormat.format(Date(projectMeta.updatedAt)),
                                onLoad = {
                                    viewModel.loadSavedProject(projectMeta.id)
                                    Toast.makeText(context, context.getString(R.string.projects_opened_toast, projectMeta.name), Toast.LENGTH_SHORT).show()
                                },
                                onExportJson = {
                                    viewModel.exportAndShareProjectJson(
                                        context,
                                        projectMeta.id,
                                        onFailure = { msg -> Toast.makeText(context, msg, Toast.LENGTH_LONG).show() }
                                    )
                                    Toast.makeText(context, context.getString(R.string.projects_exporting_project_toast, projectMeta.name), Toast.LENGTH_SHORT).show()
                                },
                                onDelete = {
                                    projectToDeleteId = projectMeta.id
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    // Delete Confirmation Dialog
    if (projectToDeleteId != null) {
        val targetProj = savedProjects.find { it.id == projectToDeleteId }
        AlertDialog(
            onDismissRequest = { projectToDeleteId = null },
            title = { Text(stringResource(R.string.projects_confirm_delete_title), fontWeight = FontWeight.Bold, color = Color.White) },
            text = {
                Text(
                    stringResource(R.string.projects_confirm_delete_body, targetProj?.name ?: ""),
                    color = AppColors.TextSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        projectToDeleteId?.let { id ->
                            viewModel.deleteSavedProject(id)
                            Toast.makeText(context, context.getString(R.string.projects_deleted_toast), Toast.LENGTH_SHORT).show()
                        }
                        projectToDeleteId = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AppColors.Error)
                ) {
                    Text(stringResource(R.string.projects_delete_final), color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { projectToDeleteId = null }) {
                    Text(stringResource(R.string.common_cancel), color = AppColors.TextSecondary)
                }
            },
            containerColor = AppColors.Surface
        )
    }

    // New Blank Project Confirmation
    if (showNewBlankConfirmation) {
        AlertDialog(
            onDismissRequest = { showNewBlankConfirmation = false },
            title = { Text(stringResource(R.string.projects_new_blank_title), fontWeight = FontWeight.Bold, color = Color.White) },
            text = {
                Text(
                    stringResource(R.string.projects_new_blank_body),
                    color = AppColors.TextSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.createNewBlankProject(context.getString(R.string.projects_new_blank_default_name, dateFormat.format(Date())))
                        showNewBlankConfirmation = false
                        Toast.makeText(context, context.getString(R.string.projects_blank_created_toast), Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AppColors.AccentDark)
                ) {
                    Text(stringResource(R.string.projects_create_new), color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { showNewBlankConfirmation = false }) {
                    Text(stringResource(R.string.common_cancel), color = AppColors.TextSecondary)
                }
            },
            containerColor = AppColors.Surface
        )
    }
}

@Composable
private fun SavedProjectCard(
    projectMeta: ProjectMetadataEntity,
    isCurrentlyActive: Boolean,
    formattedDate: String,
    onLoad: () -> Unit,
    onExportJson: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (isCurrentlyActive) AppColors.Surface else Color(0xFF131D31)
        ),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                1.dp,
                if (isCurrentlyActive) AppColors.AccentDark else AppColors.SurfaceVariant,
                RoundedCornerShape(12.dp)
            )
            .testTag("saved_project_item_${projectMeta.id}")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = projectMeta.name,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (isCurrentlyActive) {
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = AppColors.AccentDark.copy(alpha = 0.25f)
                            ) {
                                Text(
                                    text = stringResource(R.string.projects_open_now),
                                    color = AppColors.Accent,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.projects_last_updated, formattedDate, (projectMeta.roomWidthMm / 1000f), (projectMeta.roomDepthMm / 1000f), (projectMeta.roomHeightMm / 1000f)),
                        fontSize = 11.sp,
                        color = AppColors.TextSecondary
                    )
                }

                // Actions
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Export JSON button
                    IconButton(
                        onClick = onExportJson,
                        modifier = Modifier
                            .size(36.dp)
                            .testTag("export_project_json_btn_${projectMeta.id}")
                    ) {
                        Icon(
                            Icons.Default.Share,
                            contentDescription = stringResource(R.string.projects_export_json_desc),
                            tint = AppColors.Accent,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    // Delete button
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier
                            .size(36.dp)
                            .testTag("delete_project_btn_${projectMeta.id}")
                    ) {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = stringResource(R.string.projects_delete_project_desc),
                            tint = AppColors.Error,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    // Load Project button
                    Button(
                        onClick = onLoad,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isCurrentlyActive) AppColors.SurfaceVariant else AppColors.AccentDark
                        ),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        modifier = Modifier.testTag("load_project_btn_${projectMeta.id}")
                    ) {
                        Icon(
                            if (isCurrentlyActive) Icons.Default.Check else Icons.Default.FolderOpen,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = Color.White
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (isCurrentlyActive) stringResource(R.string.projects_open) else stringResource(R.string.projects_open_action),
                            fontSize = 12.sp,
                            color = Color.White
                        )
                    }
                }
            }
        }
    }
}
