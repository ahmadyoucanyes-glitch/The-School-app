package com.example.ui.school

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.SyncState
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun formatTimestampShort(millis: Long): String {
  if (millis <= 0L) return "-"
  return SimpleDateFormat("MM-dd HH:mm", Locale.US).format(Date(millis))
}

fun formatIqd(amount: Double): String {
  val nf = NumberFormat.getNumberInstance(Locale.US).apply { maximumFractionDigits = 0 }
  return "${nf.format(amount)} د.ع"
}

@Composable
fun SyncStateBadge(syncState: String, version: Long? = null, modifier: Modifier = Modifier) {
  val (label, bg, fg) =
    when (syncState) {
      SyncState.SYNCED ->
        Triple(
          "متزامن${if (version != null) " v$version" else ""}",
          MaterialTheme.colorScheme.primaryContainer,
          MaterialTheme.colorScheme.onPrimaryContainer,
        )
      SyncState.CONFLICT ->
        Triple(
          "تعارض",
          MaterialTheme.colorScheme.errorContainer,
          MaterialTheme.colorScheme.onErrorContainer,
        )
      else ->
        Triple(
          "بانتظار المزامنة",
          MaterialTheme.colorScheme.secondaryContainer,
          MaterialTheme.colorScheme.onSecondaryContainer,
        )
    }

  Surface(
    color = bg,
    shape = RoundedCornerShape(999.dp),
    modifier = modifier,
  ) {
    Text(
      text = label,
      color = fg,
      style = MaterialTheme.typography.labelSmall,
      fontWeight = FontWeight.SemiBold,
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
    )
  }
}

@Composable
fun ConnectivityStatusStrip(
  isOnline: Boolean,
  pendingCount: Int,
  failedCount: Int,
  conflictCount: Int,
  isSyncing: Boolean,
  onSyncNow: () -> Unit,
  onOpenConflicts: () -> Unit,
) {
  val containerColor =
    when {
      conflictCount > 0 || failedCount > 0 -> MaterialTheme.colorScheme.errorContainer
      !isOnline -> MaterialTheme.colorScheme.secondaryContainer
      else -> MaterialTheme.colorScheme.primaryContainer
    }
  val contentColor =
    when {
      conflictCount > 0 || failedCount > 0 -> MaterialTheme.colorScheme.onErrorContainer
      !isOnline -> MaterialTheme.colorScheme.onSecondaryContainer
      else -> MaterialTheme.colorScheme.onPrimaryContainer
    }

  Surface(color = containerColor, modifier = Modifier.fillMaxWidth()) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.weight(1f),
      ) {
        Icon(
          imageVector =
            when {
              conflictCount > 0 -> Icons.Filled.WarningAmber
              isOnline -> Icons.Filled.CloudDone
              else -> Icons.Filled.CloudOff
            },
          contentDescription = if (isOnline) "متصل بالشبكة" else "وضع عدم الاتصال",
          tint = contentColor,
          modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(8.dp))
        Column {
          Text(
            text = if (isOnline) "متصل — المزامنة التلقائية مفعّلة" else "غير متصل — العمل محفوظ محلياً في Room",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Text(
            text = "معلق: $pendingCount  |  تعارضات: $conflictCount  |  مرفوض: $failedCount",
            style = MaterialTheme.typography.labelSmall,
            color = contentColor.copy(alpha = 0.85f),
          )
        }
      }

      Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (conflictCount > 0) {
          Button(
            onClick = onOpenConflicts,
            colors =
              ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError,
              ),
            modifier = Modifier.testTag("resolve_conflicts_chip_button"),
          ) {
            Text("حل ($conflictCount)", style = MaterialTheme.typography.labelSmall)
          }
        }
        OutlinedButton(
          onClick = onSyncNow,
          enabled = !isSyncing,
          border = BorderStroke(1.dp, contentColor.copy(alpha = 0.5f)),
          modifier = Modifier.testTag("manual_sync_button"),
        ) {
          if (isSyncing) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = contentColor)
          } else {
            Icon(Icons.Filled.Sync, contentDescription = "مزامنة الآن", modifier = Modifier.size(16.dp), tint = contentColor)
            Spacer(Modifier.width(4.dp))
            Text("مزامنة", color = contentColor, style = MaterialTheme.typography.labelSmall)
          }
        }
      }
    }
  }
}

@Composable
fun SectionHeaderCard(
  title: String,
  subtitle: String,
  icon: ImageVector,
  actionLabel: String? = null,
  actionTag: String = "section_primary_action",
  onAction: (() -> Unit)? = null,
) {
  Card(
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(16.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
        Surface(
          color = MaterialTheme.colorScheme.primaryContainer,
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier.size(44.dp),
        ) {
          Icon(
            imageVector = icon,
            contentDescription = title,
            tint = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.padding(10.dp),
          )
        }
        Spacer(Modifier.width(12.dp))
        Column {
          Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
          Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
      }
      if (actionLabel != null && onAction != null) {
        Spacer(Modifier.width(8.dp))
        Button(onClick = onAction, modifier = Modifier.testTag(actionTag)) {
          Text(actionLabel)
        }
      }
    }
  }
}

@Composable
fun EmptyModuleCard(icon: ImageVector, title: String, message: String) {
  Card(
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(24.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Icon(icon, contentDescription = title, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(40.dp))
      Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
      Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
  }
}
