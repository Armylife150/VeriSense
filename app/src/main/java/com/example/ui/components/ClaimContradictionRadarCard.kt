package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddComment
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ai.ClaimCategory
import com.example.ai.ClaimClashAlert
import com.example.ai.ClaimRadarState
import com.example.ai.ExtractedClaim
import com.example.ui.theme.AmberCaution
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.CyberMagenta
import com.example.ui.theme.CyanPulse
import com.example.ui.theme.EmeraldSignal
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianSurface

/**
 * Upgrade 4: Live Claim & Contradiction Radar Strip for ScannerScreen.
 * Lets the interviewer log concrete spoken statements in real time, runs instant local
 * contradiction detection + optional Gemini AI deep radar check, and flashes Claim Clash alerts.
 */
@Composable
fun LiveClaimRadarCard(
    radarState: ClaimRadarState,
    onLogStatement: (String) -> Unit,
    onRunAiRadarScan: () -> Unit,
    modifier: Modifier = Modifier
) {
    var draftClaim by remember { mutableStateOf("") }
    val hasClash = radarState.clashes.isNotEmpty()
    val accent = if (hasClash) CrimsonAlert else CyanPulse

    HoloPanel(
        modifier = modifier
            .fillMaxWidth()
            .testTag("live_claim_radar_card"),
        accent = accent,
        contentPadding = 12.dp
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Filled.WarningAmber,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(17.dp)
                    )
                    Text(
                        text = if (hasClash) {
                            "CLAIM CLASH RADAR • ${radarState.clashes.size} ALERT${if (radarState.clashes.size == 1) "" else "S"}"
                        } else {
                            "LIVE CLAIM RADAR • ${radarState.claims.size} TRACKED"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    onClick = onRunAiRadarScan,
                    enabled = !radarState.isAiScanning && radarState.claims.isNotEmpty(),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("claim_radar_ai_scan_button"),
                    border = BorderStroke(1.dp, CyanPulse.copy(alpha = 0.6f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = CyanPulse)
                ) {
                    if (radarState.isAiScanning) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = CyanPulse)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Scanning…", style = MaterialTheme.typography.labelSmall)
                    } else {
                        Icon(imageVector = Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("AI Radar", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            // Live flashing Claim Clash banner
            radarState.clashes.firstOrNull()?.let { clash ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = CrimsonAlert.copy(alpha = 0.16f),
                    border = BorderStroke(1.2.dp, CrimsonAlert),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("live_claim_clash_banner")
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = "CLAIM CLASH (${clash.category.label.uppercase()}) • SEVERITY ${clash.severityScore}/100",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = CrimsonAlert
                        )
                        Text(
                            text = clash.explanation,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White
                        )
                    }
                }
            }

            // Quick statement logger to feed concrete facts into radar live
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = draftClaim,
                    onValueChange = { if (it.length <= 200) draftClaim = it },
                    placeholder = {
                        Text(
                            text = "Log spoken claim (e.g. 'Arrived at 9 PM alone, paid $200')",
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("live_claim_input")
                )
                OutlinedButton(
                    onClick = {
                        val trimmed = draftClaim.trim()
                        if (trimmed.isNotBlank()) {
                            onLogStatement(trimmed)
                            draftClaim = ""
                        }
                    },
                    enabled = draftClaim.isNotBlank(),
                    modifier = Modifier
                        .height(52.dp)
                        .testTag("log_live_claim_button"),
                    border = BorderStroke(1.dp, EmeraldSignal.copy(alpha = 0.7f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = EmeraldSignal)
                ) {
                    Icon(imageVector = Icons.Filled.AddComment, contentDescription = "Log claim", modifier = Modifier.size(16.dp))
                }
            }

            radarState.lastScanError?.let { err ->
                Text(
                    text = err,
                    style = MaterialTheme.typography.labelSmall,
                    color = AmberCaution
                )
            }
        }
    }
}

/**
 * Report-screen visual Claim Timeline & Contradiction Graph card.
 */
@Composable
fun ReportClaimTimelineCard(
    claims: List<ExtractedClaim>,
    clashes: List<ClaimClashAlert>,
    modifier: Modifier = Modifier
) {
    if (claims.isEmpty() && clashes.isEmpty()) return
    val accent = if (clashes.isNotEmpty()) CrimsonAlert else CyanPulse

    HoloPanel(
        modifier = modifier
            .fillMaxWidth()
            .testTag("report_claim_radar_card"),
        accent = accent,
        contentPadding = 14.dp
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "CLAIM TIMELINE & CONTRADICTION GRAPH (${claims.size} CLAIMS • ${clashes.size} CLASHES)",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = accent
            )

            clashes.forEachIndexed { idx, clash ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = CrimsonAlert.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, CrimsonAlert.copy(alpha = 0.75f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("report_claim_clash_$idx")
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "CLASH #${idx + 1} • ${clash.category.label.uppercase()} (${clash.earlierClaim.timestampLabel} ↔ ${clash.conflictingClaim.timestampLabel})",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = CrimsonAlert
                        )
                        Text(
                            text = clash.explanation,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White
                        )
                    }
                }
            }

            // Visual vertical claim timeline nodes
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                claims.take(10).forEach { claim ->
                    val nodeColor = when (claim.category) {
                        ClaimCategory.TIME -> CyanPulse
                        ClaimCategory.LOCATION -> EmeraldSignal
                        ClaimCategory.PERSON -> CyberMagenta
                        ClaimCategory.AMOUNT -> AmberCaution
                        ClaimCategory.POLARITY -> CrimsonAlert
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(nodeColor)
                        )
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = ObsidianSurface,
                            border = BorderStroke(1.dp, ObsidianBorder),
                            modifier = Modifier.weight(1f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "[${claim.timestampLabel}] ${claim.category.label.uppercase()}: ${claim.normalizedValue}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = nodeColor,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = claim.rawExcerpt,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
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
