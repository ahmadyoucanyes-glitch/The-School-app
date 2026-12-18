package com.example.ui.school

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.rbac.SchoolPermissionPolicy
import com.example.data.local.LocalDigitalOfficeDocEntity
import com.example.data.model.SchoolRole

@Composable
fun DigitalOfficeModuleScreen(
  session: TenantSessionState.Assigned,
  roomBundle: SchoolRoomBundle,
  viewModel: SchoolViewModel,
) {
  val context = LocalContext.current
  var selectedTab by rememberSaveable { mutableIntStateOf(0) }
  var showCreateDialog by remember { mutableStateOf(false) }
  var editingDoc by remember { mutableStateOf<LocalDigitalOfficeDocEntity?>(null) }

  val canWrite = SchoolPermissionPolicy.canWriteDigitalOffice(session.role)
  val tabTypes = listOf("ALL", "OUTGOING", "INCOMING", "TEMPLATE", "ARCHIVE")
  val activeFilter = tabTypes[selectedTab]
  val filtered =
    remember(roomBundle.dsoDocs, activeFilter) {
      roomBundle.dsoDocs.filter { activeFilter == "ALL" || it.docType == activeFilter }
    }

  LazyColumn(
    modifier = Modifier.fillMaxSize().padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    item {
      BoxMaxWidth {
        SectionHeaderCard(
          title = "المكتب الرقمي — المرحلة الأولى (${filtered.size})",
          subtitle = "الصادر، الوارد، القوالب، توليد PDF محلي، الأرشفة وتتبع المعاملات",
          icon = Icons.Filled.Description,
          actionLabel = if (canWrite) "كتاب جديد" else null,
          actionTag = "dso_add_button",
          onAction = { showCreateDialog = true },
        )
      }
    }

    item {
      BoxMaxWidth {
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
          Text(
            text = "نطاق المرحلة الأولى: الصادر والوارد والقوالب وتصدير PDF عبر النظام والأرشفة. محررات النصوص/الجداول/العروض الكاملة مؤجلة للمراحل اللاحقة.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.padding(12.dp),
          )
        }
      }
    }

    item {
      BoxMaxWidth {
        TabRow(selectedTabIndex = selectedTab) {
          listOf("الكل", "صادر", "وارد", "قوالب", "أرشيف").forEachIndexed { idx, label ->
            Tab(selected = selectedTab == idx, onClick = { selectedTab = idx }, text = { Text(label) })
          }
        }
      }
    }

    if (filtered.isEmpty()) {
      item {
        BoxMaxWidth {
          EmptyModuleCard(Icons.Filled.Description, "لا توجد كتب أو معاملات", "أنشئ كتاباً صادراً أو وارداً أو قالباً ثم صدّره كملف PDF.")
        }
      }
    } else {
      items(filtered, key = { it.id }) { doc ->
        BoxMaxWidth {
          Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(doc.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (canWrite) {
                  IconButton(onClick = { editingDoc = doc }) { Icon(Icons.Filled.Edit, contentDescription = "تعديل الكتاب") }
                }
              }
              Text(
                "النوع: ${doc.docType}  |  العدد: ${doc.refNumber.ifBlank { "-" }}  |  الحالة: ${doc.trackingStatus}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
              )
              if (doc.counterparty.isNotBlank()) {
                Text("الجهة: ${doc.counterparty}  |  تعميم: ${if (doc.isCircular) "نعم" else "لا"}", style = MaterialTheme.typography.bodySmall)
              }
              if (doc.body.isNotBlank()) {
                Text(doc.body, style = MaterialTheme.typography.bodySmall, maxLines = 3)
              }
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                SyncStateBadge(doc.syncState, doc.version)
                OutlinedButton(
                  onClick = {
                    val intent = viewModel.exportDsoPdfAndCreateShareIntent(context, doc)
                    if (intent != null) context.startActivity(intent)
                  },
                  modifier = Modifier.testTag("dso_export_pdf_${doc.id}"),
                ) {
                  Icon(Icons.Filled.PictureAsPdf, contentDescription = "تصدير PDF")
                  Spacer(Modifier.width(6.dp))
                  Text("توليد ومشاركة PDF")
                }
              }
            }
          }
        }
      }
    }
  }

  if (showCreateDialog || editingDoc != null) {
    DsoFormDialog(
      existing = editingDoc,
      role = session.role,
      onDismiss = {
        showCreateDialog = false
        editingDoc = null
      },
      onSave = { docType, category, refNum, title, body, counterparty, status, isCircular ->
        viewModel.saveDigitalOfficeDoc(editingDoc, docType, category, refNum, title, body, counterparty, status, isCircular)
        showCreateDialog = false
        editingDoc = null
      },
    )
  }
}

@Composable
fun AnalyticsAndSyncModuleScreen(
  session: TenantSessionState.Assigned,
  roomBundle: SchoolRoomBundle,
  viewModel: SchoolViewModel,
) {
  val presentCount = remember(roomBundle.attendance) { roomBundle.attendance.count { it.state == "PRESENT" } }
  val attRate = if (roomBundle.attendance.isEmpty()) 0 else (presentCount * 100) / roomBundle.attendance.size
  val netIqd = remember(roomBundle.financeRecords) {
    val inc = roomBundle.financeRecords.filter { it.type == "INCOME" }.sumOf { it.amountIqd }
    val exp = roomBundle.financeRecords.filter { it.type == "EXPENSE" }.sumOf { it.amountIqd }
    inc - exp
  }

  LazyColumn(
    modifier = Modifier.fillMaxSize().padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    item {
      BoxMaxWidth {
        SectionHeaderCard(
          title = "التحليلات، التعارضات، وسجل النشاط",
          subtitle = "مؤشرات فورية من Room + طابور Outbox + حل تعارضات الإصدارات",
          icon = Icons.Filled.Analytics,
        )
      }
    }

    item {
      BoxMaxWidth {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
          KpiMiniCard("الطلاب", "${roomBundle.students.size}", Modifier.weight(1f))
          KpiMiniCard("نسبة الحضور", "$attRate%", Modifier.weight(1f))
          KpiMiniCard("كتب المكتب", "${roomBundle.dsoDocs.size}", Modifier.weight(1f))
        }
      }
    }

    if (session.role in listOf(SchoolRole.PRINCIPAL, SchoolRole.VICE_PRINCIPAL, SchoolRole.ACCOUNTANT)) {
      item {
        BoxMaxWidth {
          KpiMiniCard("صافي الرصيد المالي", formatIqd(netIqd), Modifier.fillMaxWidth())
        }
      }
    }

    // --- Version Conflict Resolution Center ---
    if (roomBundle.conflicts.isNotEmpty()) {
      item {
        BoxMaxWidth {
          Text("تعارضات الإصدارات المفتوحة (${roomBundle.conflicts.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
        }
      }
      items(roomBundle.conflicts, key = { it.conflictId }) { conf ->
        BoxMaxWidth {
          Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
              Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Filled.WarningAmber, contentDescription = "تعارض إصدار", tint = MaterialTheme.colorScheme.error)
                Text("${conf.entityCollection}/${conf.entityId}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
              }
              Text("توقّع محلي: v${conf.localExpectedVersion}  |  إصدار الخادم الأحدث: v${conf.serverVersion}", style = MaterialTheme.typography.bodySmall)
              Text("التعديل المحلي: ${conf.localPayloadJson}", style = MaterialTheme.typography.labelSmall)
              Text("بيانات الخادم: ${conf.serverPayloadJson}", style = MaterialTheme.typography.labelSmall)
              Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                  onClick = { viewModel.resolveConflict(conf.conflictId, keepLocal = true) },
                  modifier = Modifier.weight(1f).testTag("conflict_keep_local_${conf.conflictId}"),
                ) { Text("اعتماد نسختي") }
                OutlinedButton(
                  onClick = { viewModel.resolveConflict(conf.conflictId, keepLocal = false) },
                  modifier = Modifier.weight(1f).testTag("conflict_accept_server_${conf.conflictId}"),
                ) { Text("اعتماد الخادم") }
              }
            }
          }
        }
      }
    }

    // --- Outbox Queue ---
    item {
      BoxMaxWidth {
        Text("طابور المزامنة Outbox (${roomBundle.outbox.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
      }
    }
    if (roomBundle.outbox.isEmpty()) {
      item {
        BoxMaxWidth {
          Card(modifier = Modifier.fillMaxWidth()) {
            Text("لا توجد عمليات معلقة؛ جميع التغييرات المحلية متزامنة مع الخادم.", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(14.dp))
          }
        }
      }
    } else {
      items(roomBundle.outbox, key = { it.outboxId }) { item ->
        BoxMaxWidth {
          Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
              Text("${item.operation} • ${item.entityCollection}/${item.entityId}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
              Text("الحالة: ${item.status} | محاولات: ${item.retryCount} | ${item.auditSummary}", style = MaterialTheme.typography.bodySmall)
              item.lastError?.let { Text("السبب: $it", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error) }
              Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { viewModel.retryOutbox(item.outboxId) }) {
                  Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.padding(end = 4.dp))
                  Text("إعادة محاولة")
                }
                TextButton(
                  onClick = { viewModel.discardOutbox(item.outboxId) },
                  colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text("حذف من الطابور") }
              }
            }
          }
        }
      }
    }

    // --- Activity & Audit Logs ---
    item {
      BoxMaxWidth {
        Text("سجل النشاط والتدقيق (${roomBundle.auditLogs.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
      }
    }
    items(roomBundle.auditLogs, key = { it.id }) { log ->
      BoxMaxWidth {
        Card(modifier = Modifier.fillMaxWidth()) {
          Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
              Text("${log.actionType} • ${log.targetCollection}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
              Text(formatTimestampShort(log.timestampMillis), style = MaterialTheme.typography.labelSmall)
            }
            Text(log.summary, style = MaterialTheme.typography.bodySmall)
            Text(
              "المدرسة: ${log.schoolId} | المنفّذ: ${log.actorName} (${log.actorRole}) | ${if (log.isServerConfirmed) "مؤكد من الخادم" else "محلي غير متزامن"}",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    }
  }
}

@Composable
private fun KpiMiniCard(label: String, value: String, modifier: Modifier = Modifier) {
  Card(modifier = modifier, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
      Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DsoFormDialog(
  existing: LocalDigitalOfficeDocEntity?,
  role: SchoolRole,
  onDismiss: () -> Unit,
  onSave: (String, String, String, String, String, String, String, Boolean) -> Unit,
) {
  var docType by remember { mutableStateOf(existing?.docType ?: "OUTGOING") }
  var category by remember { mutableStateOf(existing?.category ?: if (role == SchoolRole.ACCOUNTANT) "FINANCE" else "GENERAL") }
  var refNumber by remember { mutableStateOf(existing?.refNumber ?: "101") }
  var title by remember { mutableStateOf(existing?.title ?: "") }
  var body by remember { mutableStateOf(existing?.body ?: "") }
  var counterparty by remember { mutableStateOf(existing?.counterparty ?: "المديرية العامة للتربية") }
  var status by remember { mutableStateOf(existing?.trackingStatus ?: "REGISTERED") }
  var isCircular by remember { mutableStateOf(existing?.isCircular ?: false) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(if (existing == null) "معاملة مكتب رقمي جديدة" else "تحديث المعاملة") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          listOf("OUTGOING", "INCOMING", "TEMPLATE", "ARCHIVE").forEach { dt ->
            FilterChip(selected = docType == dt, onClick = { docType = dt }, label = { Text(dt) })
          }
        }
        if (role != SchoolRole.ACCOUNTANT) {
          FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("GENERAL", "FINANCE", "HR_ADMIN").forEach { cat ->
              FilterChip(selected = category == cat, onClick = { category = cat }, label = { Text(cat) })
            }
          }
        }
        OutlinedTextField(value = refNumber, onValueChange = { refNumber = it }, label = { Text("العدد / الرقم المرجعي") }, singleLine = true)
        OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("عنوان الكتاب / الموضوع") }, singleLine = true)
        OutlinedTextField(value = counterparty, onValueChange = { counterparty = it }, label = { Text("الجهة الصادر إليها / الوارد منها") }, singleLine = true)
        OutlinedTextField(value = body, onValueChange = { body = it }, label = { Text("نص الكتاب") }, minLines = 3)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          listOf("REGISTERED", "DISPATCHED", "RECEIVED", "ARCHIVED").forEach { st ->
            FilterChip(selected = status == st, onClick = { status = st }, label = { Text(st) })
          }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
          Text("نشر كتعميم للمعلمين")
          Switch(checked = isCircular, onCheckedChange = { isCircular = it })
        }
      }
    },
    confirmButton = {
      Button(onClick = { onSave(docType, category, refNumber, title, body, counterparty, status, isCircular) }) { Text("حفظ") }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
  )
}
