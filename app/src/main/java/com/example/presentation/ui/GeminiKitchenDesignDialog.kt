package com.example.presentation.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.core.ai.AiDesignUiState
import com.example.core.ai.AiProvider
import com.example.core.ai.KitchenAiStylePreference
import com.example.core.units.MeasurementUnitSystem
import com.example.domain.model.RoomLayoutShape
import com.example.domain.model.RoomStructure
import com.example.domain.repository.KitchenProject

@Composable
fun GeminiKitchenDesignDialog(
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
    var widthInput by rememberSaveable(currentRoom.widthMm) { mutableStateOf(currentRoom.widthMm.toInt().toString()) }
    var depthInput by rememberSaveable(currentRoom.depthMm) { mutableStateOf(currentRoom.depthMm.toInt().toString()) }
    var heightInput by rememberSaveable(currentRoom.heightMm) { mutableStateOf(currentRoom.heightMm.toInt().toString()) }
    var selectedShape by remember(currentRoom.layoutShape) { mutableStateOf(currentRoom.layoutShape) }
    var selectedStyle by remember { mutableStateOf(KitchenAiStylePreference.ROYAL_OAK_AND_CHARCOAL) }
    var includeIsland by rememberSaveable { mutableStateOf(currentRoom.widthMm >= 4200f && currentRoom.depthMm >= 3600f) }
    var customNotes by rememberSaveable { mutableStateOf("") }
    // v1.7/v1.8 — free provider key (Gemini or Groq), encrypted on-device.
    var apiKeyInput by remember(aiProvider) { mutableStateOf("") }
    val hasApiKey = if (aiProvider == AiProvider.GEMINI) hasGeminiApiKey else hasGroqApiKey
    var showKeyField by rememberSaveable(aiProvider, hasApiKey) { mutableStateOf(!hasApiKey) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = AppColors.Background,
            tonalElevation = 16.dp,
            border = BorderStroke(1.dp, AppColors.PurpleLight.copy(alpha = 0.6f)),
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .heightIn(max = 720.dp)
                .padding(6.dp)
                .imePadding()
                .testTag("gemini_ai_designer_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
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
                        Surface(
                            shape = CircleShape,
                            color = AppColors.Purple.copy(alpha = 0.25f),
                            border = BorderStroke(1.dp, AppColors.PurplePale)
                        ) {
                            Icon(
                                imageVector = Icons.Default.AutoAwesome,
                                contentDescription = "Gemini AI",
                                tint = AppColors.PurpleMist,
                                modifier = Modifier.padding(8.dp).size(20.dp)
                            )
                        }
                        Column {
                            Text(
                                text = "مهندس المطابخ الذكي بالذكاء الاصطناعي",
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 15.sp,
                                color = Color.White
                            )
                            Text(
                                text = "Gemini أو Groq — تصميم مطبخ متكامل ثلاثي الأبعاد حسب أبعاد غرفتك والنمط المفضل",
                                fontSize = 11.sp,
                                color = AppColors.PurplePale
                            )
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "إغلاق", tint = AppColors.TextSecondary)
                    }
                }

                // 0. Provider choice (v1.8) — Gemini or Groq, both free keys.
                Text(
                    text = "اختر مزود الذكاء الاصطناعي (كلاهما مجاني، بلا بطاقة):",
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    color = AppColors.PurpleMist
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AiProvider.entries.forEach { provider ->
                        val isSel = aiProvider == provider
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isSel) AppColors.PurpleDeep.copy(alpha = 0.45f) else AppColors.Surface,
                            border = BorderStroke(
                                width = if (isSel) 1.5.dp else 1.dp,
                                color = if (isSel) AppColors.PurplePale else AppColors.SurfaceVariant
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .clickable { onSelectProvider(provider) }
                                .testTag("ai_provider_${provider.id}_chip")
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = provider.arabicTitle,
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp
                                    )
                                    if (isSel) {
                                        Icon(
                                            imageVector = Icons.Default.Check,
                                            contentDescription = "محدد",
                                            tint = AppColors.PurplePale,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = provider.subtitleAr,
                                    color = AppColors.TextSecondary,
                                    fontSize = 10.sp
                                )
                            }
                        }
                    }
                }

                // 0.5 Free API key for the selected provider — encrypted on-device.
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (hasApiKey) AppColors.SuccessDeep.copy(alpha = 0.4f) else AppColors.WarningDeepest.copy(alpha = 0.45f),
                    border = BorderStroke(
                        1.dp,
                        if (hasApiKey) AppColors.Success else AppColors.Warning
                    ),
                    modifier = Modifier.fillMaxWidth().testTag("ai_provider_key_card")
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = if (hasApiKey) "🔑 مفتاح ${aiProvider.arabicTitle} محفوظ ✓" else "🔑 مفتاح ${aiProvider.arabicTitle} المجاني (مطلوب ليعمل التوليد)",
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            color = Color.White
                        )
                        Text(
                            text = aiProvider.keySourceAr + " يُحفظ مشفّراً على جهازك فقط، ولا يُرسل إلا إلى ${aiProvider.arabicTitle}.",
                            fontSize = 10.sp,
                            color = AppColors.TextSecondary
                        )
                        if (hasApiKey && !showKeyField) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                OutlinedButton(
                                    onClick = { showKeyField = true },
                                    modifier = Modifier.weight(1f).testTag("change_ai_provider_key_button")
                                ) { Text("تغيير المفتاح", fontSize = 11.sp) }
                                OutlinedButton(
                                    onClick = { onClearApiKey(aiProvider) },
                                    modifier = Modifier.weight(1f).testTag("clear_ai_provider_key_button")
                                ) { Text("مسح المفتاح", fontSize = 11.sp) }
                            }
                        } else {
                            OutlinedTextField(
                                value = apiKeyInput,
                                onValueChange = { apiKeyInput = it.trim() },
                                label = { Text("الصق مفتاح ${aiProvider.arabicTitle} هنا", fontSize = 11.sp) },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                modifier = Modifier.fillMaxWidth().testTag("ai_provider_key_input")
                            )
                            Button(
                                onClick = {
                                    if (apiKeyInput.isNotBlank()) {
                                        onSaveApiKey(aiProvider, apiKeyInput)
                                        apiKeyInput = ""
                                        showKeyField = false
                                    }
                                },
                                enabled = apiKeyInput.isNotBlank(),
                                colors = ButtonDefaults.buttonColors(containerColor = AppColors.Purple),
                                modifier = Modifier.fillMaxWidth().testTag("save_ai_provider_key_button")
                            ) {
                                Text("حفظ المفتاح", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                        }
                    }
                }

                // 1. Room Dimensions Input
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = AppColors.Surface,
                    border = BorderStroke(1.dp, AppColors.SurfaceVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val wMm = widthInput.toFloatOrNull() ?: currentRoom.widthMm
                        val dMm = depthInput.toFloatOrNull() ?: currentRoom.depthMm
                        val hMm = heightInput.toFloatOrNull() ?: currentRoom.heightMm
                        Text(
                            text = "1. أبعاد الغرفة بالمليمتر (${MeasurementUnitSystem.formatLength(wMm, unitSystem)} × ${MeasurementUnitSystem.formatLength(dMm, unitSystem)}):",
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            color = AppColors.Accent
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = widthInput,
                                onValueChange = { widthInput = it.filter { ch -> ch.isDigit() } },
                                label = { Text("العرض X (مم)", fontSize = 10.sp) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier.weight(1f).testTag("ai_room_width_input")
                            )
                            OutlinedTextField(
                                value = depthInput,
                                onValueChange = { depthInput = it.filter { ch -> ch.isDigit() } },
                                label = { Text("العمق Z (مم)", fontSize = 10.sp) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier.weight(1f).testTag("ai_room_depth_input")
                            )
                            OutlinedTextField(
                                value = heightInput,
                                onValueChange = { heightInput = it.filter { ch -> ch.isDigit() } },
                                label = { Text("الارتفاع Y (مم)", fontSize = 10.sp) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier.weight(1f).testTag("ai_room_height_input")
                            )
                        }

                        // Layout Shape Selector
                        Text(
                            text = "شكل التوزيع المعماري للغرفة:",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 11.sp,
                            color = AppColors.TextSecondary
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            RoomLayoutShape.entries.forEach { shape ->
                                val isSel = selectedShape == shape
                                FilterChip(
                                    selected = isSel,
                                    onClick = { selectedShape = shape },
                                    label = { Text(shape.titleAr, fontSize = 10.sp) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "تضمين جزيرة مطبخ وسطية / بار إفطار (إن سمحت المساحة)",
                                color = AppColors.TextBright,
                                fontSize = 11.sp
                            )
                            Switch(
                                checked = includeIsland,
                                onCheckedChange = { includeIsland = it }
                            )
                        }
                    }
                }

                // 2. Style Preferences
                Text(
                    text = "2. اختر تفضيلات النمط المعماري والخامات:",
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    color = AppColors.PurpleMist
                )

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    KitchenAiStylePreference.entries.forEach { style ->
                        val isSelected = selectedStyle == style
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (isSelected) AppColors.PurpleDeep.copy(alpha = 0.45f) else AppColors.Surface,
                            border = BorderStroke(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) AppColors.PurplePale else AppColors.SurfaceVariant
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedStyle = style }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .background(Color(style.defaultCabinetMaterial.colorHex), CircleShape)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = style.arabicTitle,
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp
                                    )
                                    Text(
                                        text = style.subtitleAr,
                                        color = AppColors.TextSecondary,
                                        fontSize = 10.sp
                                    )
                                }
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = "محدد",
                                        tint = AppColors.PurplePale
                                    )
                                }
                            }
                        }
                    }
                }

                // Optional custom notes
                OutlinedTextField(
                    value = customNotes,
                    onValueChange = { customNotes = it },
                    label = { Text("ملاحظات إضافية لـ Gemini (اختياري: مثل زيادة الأدراج أو فيترينة زجاجية)", fontSize = 11.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("ai_custom_notes_input")
                )

                // Generate Button
                Button(
                    onClick = {
                        val w = (widthInput.toFloatOrNull() ?: currentRoom.widthMm).coerceIn(2400f, 8000f)
                        val d = (depthInput.toFloatOrNull() ?: currentRoom.depthMm).coerceIn(2200f, 8000f)
                        val h = (heightInput.toFloatOrNull() ?: currentRoom.heightMm).coerceIn(2400f, 3600f)
                        onGenerateDesign(w, d, h, selectedShape, selectedStyle, includeIsland, customNotes)
                    },
                    enabled = aiState !is AiDesignUiState.Loading && hasApiKey,
                    colors = ButtonDefaults.buttonColors(containerColor = AppColors.Purple),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("generate_gemini_kitchen_button")
                ) {
                    if (aiState is AiDesignUiState.Loading) {
                        CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("جاري هندسة المطبخ عبر ${aiProvider.arabicTitle}...", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    } else {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("توليد تصميم مطبخ متكامل بالذكاء الاصطناعي (Gemini AI)", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
                if (!hasApiKey) {
                    Text(
                        text = "⚠️ أدخل مفتاح ${aiProvider.arabicTitle} المجاني أعلاه أولاً — زر التوليد يعمل بعد حفظ المفتاح.",
                        fontSize = 11.sp,
                        color = AppColors.WarningLight,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                // AI Result / Error Display
                when (aiState) {
                    is AiDesignUiState.Idle -> {}
                    is AiDesignUiState.Loading -> {}
                    is AiDesignUiState.Error -> {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = AppColors.ErrorDeepest.copy(alpha = 0.55f),
                            border = BorderStroke(1.dp, AppColors.Error),
                            modifier = Modifier.fillMaxWidth().testTag("gemini_ai_error_banner")
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Default.Warning, contentDescription = null, tint = AppColors.ErrorPale)
                                Text(
                                    text = aiState.message,
                                    color = AppColors.ErrorSoft,
                                    fontSize = 11.sp,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                    is AiDesignUiState.Success -> {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = AppColors.SuccessDeep.copy(alpha = 0.4f),
                            border = BorderStroke(1.5.dp, AppColors.Success),
                            modifier = Modifier.fillMaxWidth().testTag("gemini_ai_success_card")
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "✨ التصميم المقترح: ${aiState.proposalTitle}",
                                    color = AppColors.SuccessLight,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 14.sp
                                )
                                Text(
                                    text = aiState.architecturalSummaryAr,
                                    color = AppColors.TextBright,
                                    fontSize = 11.sp
                                )
                                if (aiState.ergonomicNotesAr.isNotBlank()) {
                                    Text(
                                        text = "📐 مثلث العمل ومعايير التركيب: ${aiState.ergonomicNotesAr}",
                                        color = AppColors.AccentPale,
                                        fontSize = 11.sp
                                    )
                                }
                                if (aiState.lightingRecommendationAr.isNotBlank()) {
                                    Text(
                                        text = "💡 توصيات الإضاءة: ${aiState.lightingRecommendationAr}",
                                        color = AppColors.WarningPale,
                                        fontSize = 11.sp
                                    )
                                }
                                if (aiState.suggestedAccessoriesAr.isNotEmpty()) {
                                    Text(
                                        text = "🔩 الإكسسوارات الداخلية المقترحة: ${aiState.suggestedAccessoriesAr.joinToString(" • ")}",
                                        color = AppColors.PurpleMist,
                                        fontSize = 10.sp
                                    )
                                }
                                Text(
                                    text = "عدد الوحدات المولّدة: ${aiState.generatedProject.elements.size} وحدة ثلاثية الأبعاد جاهزة للتركيب",
                                    color = AppColors.SuccessPale,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp
                                )

                                Spacer(modifier = Modifier.height(4.dp))

                                Button(
                                    onClick = {
                                        onApplyGeneratedProject(aiState.generatedProject)
                                        onDismiss()
                                    },
                                    // v1.12 (P0-1) — never offer to apply an empty design.
                                    enabled = aiState.generatedProject.elements.isNotEmpty(),
                                    colors = ButtonDefaults.buttonColors(containerColor = AppColors.Success),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("apply_gemini_design_button")
                                ) {
                                    Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "تطبيق التصميم فوراً في بيئة 3D / 2D",
                                        fontWeight = FontWeight.ExtraBold,
                                        color = AppColors.SuccessDeep
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
