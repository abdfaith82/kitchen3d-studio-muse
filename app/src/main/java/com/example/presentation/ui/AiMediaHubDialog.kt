package com.example.presentation.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.sp
import com.example.core.ai.AiDesignUiState
import com.example.core.ai.AiProvider
import com.example.core.ai.KitchenAiStylePreference
import com.example.core.units.MeasurementUnitSystem
import com.example.domain.model.RoomLayoutShape
import com.example.domain.model.RoomStructure
import com.example.domain.repository.KitchenProject
import com.example.presentation.viewmodel.AiMediaHubTab

/**
 * Phase C Slice 4 — AI & media hub (audit F18).
 *
 * Merges 2 dialogs into one tabbed dialog (all features kept as tabs):
 * - [AiMediaHubTab.GEMINI]: GeminiAiDesigner (AI kitchen design, Gemini/Groq)
 * - [AiMediaHubTab.MEDIA]: KitchenMedia (text -> image -> video chain)
 *
 * Both tabs stay composed (keep-alive): the media tab polls an in-flight
 * video generation job, and disposing it would drop the job reference.
 */
@Composable
fun AiMediaHubDialog(
    initialTab: AiMediaHubTab,
    currentRoom: RoomStructure,
    unitSystem: MeasurementUnitSystem,
    aiState: AiDesignUiState,
    aiProvider: AiProvider,
    hasGeminiApiKey: Boolean,
    hasGroqApiKey: Boolean,
    onSelectProvider: (AiProvider) -> Unit,
    onSaveApiKey: (AiProvider, String) -> Unit,
    onClearApiKey: (AiProvider) -> Unit,
    onGenerateDesign: (
        widthMm: Float,
        depthMm: Float,
        heightMm: Float,
        layoutShape: RoomLayoutShape,
        style: KitchenAiStylePreference,
        includeIsland: Boolean,
        customNotes: String
    ) -> Unit,
    onApplyGeneratedProject: (KitchenProject) -> Unit,
    onDismiss: () -> Unit
) {
    var tab by rememberSaveable(initialTab) { mutableIntStateOf(initialTab.ordinal) }
    val tabTitles = listOf("مهندس AI", "صور وفيديو")

    DialogScaffold(
        title = "الذكاء الاصطناعي والوسائط",
        icon = Icons.Default.AutoAwesome,
        onDismiss = onDismiss,
        testTag = "ai_media_hub_dialog",
        dismissOnClickOutside = false,
        imePadding = true
    ) {
        ScrollableTabRow(selectedTabIndex = tab, containerColor = AppColors.Surface) {
            tabTitles.forEachIndexed { index, title ->
                Tab(
                    selected = tab == index,
                    onClick = { tab = index },
                    modifier = Modifier.testTag("ai_media_hub_tab_$index"),
                    text = { Text(title, fontSize = 12.sp) }
                )
            }
        }
        Box(modifier = Modifier.weight(1f)) {
            HubTabContent(visible = tab == AiMediaHubTab.GEMINI.ordinal) {
                GeminiKitchenDesignDialogContent(
                    currentRoom = currentRoom,
                    unitSystem = unitSystem,
                    aiState = aiState,
                    aiProvider = aiProvider,
                    hasGeminiApiKey = hasGeminiApiKey,
                    hasGroqApiKey = hasGroqApiKey,
                    onSelectProvider = onSelectProvider,
                    onSaveApiKey = onSaveApiKey,
                    onClearApiKey = onClearApiKey,
                    onGenerateDesign = onGenerateDesign,
                    onApplyGeneratedProject = onApplyGeneratedProject,
                    onDismiss = onDismiss
                )
            }
            HubTabContent(visible = tab == AiMediaHubTab.MEDIA.ordinal) {
                KitchenMediaDialogContent(
                    currentRoom = currentRoom,
                    onDismiss = onDismiss
                )
            }
        }
    }
}
