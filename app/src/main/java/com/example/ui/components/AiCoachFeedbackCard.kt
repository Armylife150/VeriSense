package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.AiFeedbackRule
import com.example.ui.theme.AmberCaution
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.CyberMagenta
import com.example.ui.theme.CyanPulse
import com.example.ui.theme.EmeraldSignal
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.SlateTextSecondary

private val QUICK_CORRECTION_PROMPTS = listOf(
    "Verdict was wrong — they were telling the truth",
    "Verdict was wrong — they were being deceptive",
    "You misread their lips / spoken words",
    "That gaze or blink is their normal habit, not lying",
    "Voice sounded tense because of background noise"
)

@Composable
fun AiCoachFeedbackCard(
    learnedRules: List<AiFeedbackRule>,
    isCoachingAi: Boolean,
    lastAiReply: String?,
    coachError: String?,
    onSubmitCorrection: (String) -> Unit,
    onDeleteRule: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var feedbackText by rememberSaveable { mutableStateOf("") }

    HoloPanel(
        modifier = modifier
            .fillMaxWidth()
            .testTag("ai_feedback_card"),
        accent = CyberMagenta,
        contentPadding = 16.dp
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
                        imageVector = Icons.Filled.Psychology,
                        contentDescription = null,
                        tint = CyberMagenta,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = "COACH & CORRECT AI",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = CyberMagenta
                        )
                        Text(
                            text = "Tell the AI what it got wrong — it learns & remembers for every future scan.",
                            style = MaterialTheme.typography.bodySmall,
                            color = SlateTextSecondary
                        )
                    }
                }
                if (learnedRules.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = EmeraldSignal.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, EmeraldSignal.copy(alpha = 0.45f))
                    ) {
                        Text(
                            text = "${learnedRules.size} LEARNED",
                            style = MaterialTheme.typography.labelSmall,
                            color = EmeraldSignal,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            // Quick feedback chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                QUICK_CORRECTION_PROMPTS.forEach { preset ->
                    FilterChip(
                        selected = feedbackText == preset,
                        onClick = { feedbackText = preset },
                        label = {
                            Text(
                                text = preset,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = CyberMagenta.copy(alpha = 0.2f),
                            selectedLabelColor = CyberMagenta
                        )
                    )
                }
            }

            OutlinedTextField(
                value = feedbackText,
                onValueChange = { feedbackText = it.take(600) },
                placeholder = {
                    Text(
                        text = "Explain what the AI missed or misread so it remembers next time…",
                        style = MaterialTheme.typography.bodySmall
                    )
                },
                minLines = 2,
                maxLines = 4,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("ai_feedback_input"),
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = CyberMagenta,
                    unfocusedBorderColor = ObsidianBorder,
                    focusedContainerColor = ObsidianElevated,
                    unfocusedContainerColor = ObsidianElevated
                )
            )

            Button(
                onClick = {
                    val trimmed = feedbackText.trim()
                    if (trimmed.isNotEmpty()) {
                        onSubmitCorrection(trimmed)
                        feedbackText = ""
                    }
                },
                enabled = !isCoachingAi && feedbackText.trim().isNotEmpty(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("send_ai_feedback_button"),
                shape = HoloButtonShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = CyberMagenta,
                    contentColor = Color.White
                )
            ) {
                if (isCoachingAi) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "AI is learning from your feedback…",
                        style = MaterialTheme.typography.labelLarge
                    )
                } else {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Correct & Teach AI",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            if (!lastAiReply.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = EmeraldSignal.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, EmeraldSignal.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("ai_coach_reply_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = EmeraldSignal,
                            modifier = Modifier.size(18.dp)
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "AI LEARNED & REMEMBERED",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = EmeraldSignal
                            )
                            Text(
                                text = lastAiReply,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            if (!coachError.isNullOrBlank()) {
                Text(
                    text = coachError,
                    style = MaterialTheme.typography.bodySmall,
                    color = AmberCaution
                )
            }

            if (learnedRules.isNotEmpty()) {
                HorizontalDivider(color = ObsidianBorder.copy(alpha = 0.45f))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.AutoFixHigh,
                        contentDescription = null,
                        tint = CyanPulse,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "AI MEMORY BANK (APPLIED TO ALL FUTURE SCANS)",
                        style = MaterialTheme.typography.labelSmall,
                        color = CyanPulse
                    )
                }

                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.testTag("ai_memory_bank_list")
                ) {
                    learnedRules.forEach { rule ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = ObsidianVoid.copy(alpha = 0.72f),
                            border = BorderStroke(1.dp, ObsidianBorder.copy(alpha = 0.7f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(50),
                                        color = CyanPulse.copy(alpha = 0.14f)
                                    ) {
                                        Text(
                                            text = rule.category,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = CyanPulse,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp)
                                        )
                                    }
                                    Text(
                                        text = rule.learnedLesson,
                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "From your note: “${rule.userCorrection}”",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = SlateTextSecondary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(
                                    onClick = { onDeleteRule(rule.id) },
                                    modifier = Modifier.testTag("delete_ai_lesson_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.DeleteOutline,
                                        contentDescription = "Forget learned AI rule",
                                        tint = CrimsonAlert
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
