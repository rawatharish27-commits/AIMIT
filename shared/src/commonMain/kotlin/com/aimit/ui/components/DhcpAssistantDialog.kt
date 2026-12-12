package com.aimit.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Router
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aimit.ui.theme.AimitColors
import com.aimit.ui.theme.LocalMonoFontFamily

@Composable
fun DhcpAssistantDialog(
  detectedIp: String,
  autoPaperFailoverEnabled: Boolean,
  onToggleAutoPaperFailover: (Boolean) -> Unit,
  onDismiss: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val monoFont = LocalMonoFontFamily.current
  val clipboardManager = LocalClipboardManager.current
  var isCopied by remember { mutableStateOf(false) }

  val effectiveIp = detectedIp.ifBlank { "223.191.121.230" }

  AlertDialog(
    onDismissRequest = onDismiss,
    modifier = modifier.testTag("dhcp_assistant_dialog"),
    containerColor = AimitColors.TerminalSurfaceElevated,
    title = {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Icon(
            imageVector = Icons.Outlined.Router,
            contentDescription = "DHCP IP Assistant",
            tint = AimitColors.CyanAccent,
            modifier = Modifier.size(22.dp),
          )
          Spacer(modifier = Modifier.width(8.dp))
          Text(
            text = "Mobile DHCP IP Assistant",
            style = MaterialTheme.typography.titleMedium,
            color = AimitColors.TextPrimary,
            fontWeight = FontWeight.Bold,
          )
        }
      }
    },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        // Diagnosis Box
        Surface(
          modifier = Modifier.fillMaxWidth(),
          shape = RoundedCornerShape(8.dp),
          color = AimitColors.ObsidianVoid,
          border = BorderStroke(1.dp, AimitColors.CyanAccent.copy(alpha = 0.45f)),
        ) {
          Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
              text = "CURRENT DETECTED PUBLIC IP",
              fontFamily = monoFont,
              fontSize = 9.sp,
              fontWeight = FontWeight.Bold,
              color = AimitColors.TextMuted,
            )
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = effectiveIp,
                fontFamily = monoFont,
                fontSize = 18.sp,
                fontWeight = FontWeight.ExtraBold,
                color = AimitColors.CyanAccent,
              )
              Button(
                onClick = {
                  clipboardManager.setText(AnnotatedString(effectiveIp))
                  isCopied = true
                },
                colors = ButtonDefaults.buttonColors(
                  containerColor = if (isCopied) AimitColors.EmeraldBull else AimitColors.TerminalSurface,
                  contentColor = if (isCopied) AimitColors.ObsidianVoid else AimitColors.TextPrimary,
                ),
                shape = RoundedCornerShape(6.dp),
                border = BorderStroke(1.dp, if (isCopied) AimitColors.EmeraldBull else AimitColors.TerminalBorder),
                modifier = Modifier.testTag("copy_ip_button"),
              ) {
                Icon(
                  imageVector = if (isCopied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                  contentDescription = "Copy IP",
                  modifier = Modifier.size(14.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                  text = if (isCopied) "Copied!" else "Copy IP",
                  fontFamily = monoFont,
                  fontSize = 11.sp,
                  fontWeight = FontWeight.Bold,
                )
              }
            }
          }
        }

        // Explanation
        Text(
          text = "Angel One SmartAPI enforces a registered Static IP. However, Indian mobile networks (Jio / Airtel / Vi) use dynamic DHCP / CGNAT which changes your IP address on reconnect.",
          style = MaterialTheme.typography.bodySmall,
          color = AimitColors.TextSecondary,
          fontSize = 11.sp,
        )

        // Step-by-Step Resolution Guide
        Surface(
          modifier = Modifier.fillMaxWidth(),
          shape = RoundedCornerShape(8.dp),
          color = AimitColors.TerminalSurface,
          border = BorderStroke(1.dp, AimitColors.TerminalBorder),
        ) {
          Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
              Icon(
                imageVector = Icons.Outlined.Info,
                contentDescription = "Instructions",
                tint = AimitColors.AmberWait,
                modifier = Modifier.size(16.dp),
              )
              Spacer(modifier = Modifier.width(6.dp))
              Text(
                text = "How to Update in Angel One Portal:",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = AimitColors.TextPrimary,
              )
            }
            Text(
              text = "1. Open smartapi.angelone.in on browser\n" +
                "2. Go to 'My Apps' -> Select your trading app -> Click 'Edit'\n" +
                "3. In 'Allowed IP Addresses' field, paste this IP:\n" +
                "   $effectiveIp\n" +
                "4. Save changes. Token requests will immediately authenticate!",
              fontFamily = monoFont,
              fontSize = 10.sp,
              color = AimitColors.TextPrimary,
            )
          }
        }

        // Auto-Failover to Paper Mode Safeguard Toggle
        Surface(
          modifier = Modifier.fillMaxWidth(),
          shape = RoundedCornerShape(8.dp),
          color = AimitColors.ObsidianVoid,
          border = BorderStroke(
            1.dp,
            if (autoPaperFailoverEnabled) AimitColors.EmeraldBull.copy(alpha = 0.5f) else AimitColors.TerminalBorder
          ),
        ) {
          Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
              Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                  imageVector = Icons.Outlined.Shield,
                  contentDescription = "Auto Safeguard",
                  tint = if (autoPaperFailoverEnabled) AimitColors.EmeraldBull else AimitColors.TextMuted,
                  modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                  text = "Zero-Interruption Auto Failover",
                  style = MaterialTheme.typography.labelMedium,
                  fontWeight = FontWeight.Bold,
                  color = if (autoPaperFailoverEnabled) AimitColors.EmeraldBull else AimitColors.TextPrimary,
                )
              }
              Spacer(modifier = Modifier.height(3.dp))
              Text(
                text = "If Angel One blocks order due to DHCP IP mismatch (AG7002), automatically execute in Paper Mode with real live tick prices so no 7-agent setup is missed.",
                fontSize = 10.sp,
                color = AimitColors.TextSecondary,
              )
            }
            Switch(
              checked = autoPaperFailoverEnabled,
              onCheckedChange = onToggleAutoPaperFailover,
              colors = SwitchDefaults.colors(
                checkedThumbColor = AimitColors.ObsidianVoid,
                checkedTrackColor = AimitColors.EmeraldBull,
                uncheckedThumbColor = AimitColors.TextMuted,
                uncheckedTrackColor = AimitColors.TerminalSurface,
              ),
              modifier = Modifier.testTag("auto_paper_failover_switch"),
            )
          }
        }
      }
    },
    confirmButton = {
      Button(
        onClick = onDismiss,
        colors = ButtonDefaults.buttonColors(
          containerColor = AimitColors.CyanAccent,
          contentColor = AimitColors.ObsidianVoid,
        ),
        shape = RoundedCornerShape(6.dp),
      ) {
        Text("Done", fontWeight = FontWeight.Bold)
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) {
        Text("Close", color = AimitColors.TextSecondary)
      }
    },
  )
}
