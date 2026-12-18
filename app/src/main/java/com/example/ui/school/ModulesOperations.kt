package com.example.ui.school

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.rbac.SchoolPermissionPolicy
import com.example.data.local.LocalCalendarEventEntity
import com.example.data.local.LocalEduMaterialEntity
import com.example.data.local.LocalStudentBillingEntity
import com.example.data.model.SchoolRole
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CalendarModuleScreen(
  session: TenantSessionState.Assigned,
  roomBundle: SchoolRoomBundle,
  viewModel: SchoolViewModel,
) {
  var filterType by rememberSaveable { mutableStateOf("ALL") }
  var showCreateDialog by remember { mutableStateOf(false) }
  var editingEvent by remember { mutableStateOf<LocalCalendarEventEntity?>(null) }

  val canWrite =
    SchoolPermissionPolicy.canWriteCalendarSchoolWide(session.role) || session.role == SchoolRole.TEACHER
  val filtered =
    remember(roomBundle.calendarEvents, filterType) {
      roomBundle.calendarEvents.filter { filterType == "ALL" || it.eventType == filterType }
    }

  LazyColumn(
    modifier = Modifier.fillMaxSize().padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    item {
      BoxMaxWidth {
        SectionHeaderCard(
          title = "التقويم الأكاديمي والجدول (${filtered.size})",
          subtitle = "الحصص، الامتحانات، العطل، والاجتماعات المدرسية",
          icon = Icons.Filled.CalendarMonth,
          actionLabel = if (canWrite) "إضافة حدث" else null,
          actionTag = "cal_add_button",
          onAction = { showCreateDialog = true },
        )
      }
    }

    item {
      BoxMaxWidth {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          listOf("ALL" to "الكل", "CLASS_SESSION" to "حصة", "EXAM" to "امتحان", "ACADEMIC_EVENT" to "فعالية", "HOLIDAY" to "عطلة", "MEETING" to "اجتماع").forEach { (code, label) ->
            FilterChip(selected = filterType == code, onClick = { filterType = code }, label = { Text(label) })
          }
        }
      }
    }

    if (filtered.isEmpty()) {
      item {
        BoxMaxWidth {
          EmptyModuleCard(Icons.Filled.CalendarMonth, "لا توجد أحداث مجدولة", "أضف موعد حصة أو امتحان أو عطلة ليظهر لجميع أعضاء المدرسة.")
        }
      }
    } else {
      items(filtered, key = { it.id }) { ev ->
        BoxMaxWidth {
          Card(modifier = Modifier.fillMaxWidth()) {
            Row(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
              Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(ev.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text("${ev.dateIso} • ${ev.timeSlot} | النوع: ${ev.eventType} | الصف: ${ev.classId}", style = MaterialTheme.typography.bodySmall)
                SyncStateBadge(ev.syncState, ev.version)
              }
              if (canWrite) {
                IconButton(onClick = { editingEvent = ev }) { Icon(Icons.Filled.Edit, contentDescription = "تعديل الحدث") }
              }
            }
          }
        }
      }
    }
  }

  if (showCreateDialog || editingEvent != null) {
    CalendarEventDialog(
      existing = editingEvent,
      role = session.role,
      classIds = roomBundle.classes.map { it.classId },
      onDismiss = {
        showCreateDialog = false
        editingEvent = null
      },
      onSave = { title, type, dateIso, timeSlot, classId ->
        viewModel.saveCalendarEvent(editingEvent, title, type, dateIso, timeSlot, classId)
        showCreateDialog = false
        editingEvent = null
      },
    )
  }
}

@Composable
fun FinanceModuleScreen(
  session: TenantSessionState.Assigned,
  roomBundle: SchoolRoomBundle,
  viewModel: SchoolViewModel,
) {
  var selectedTab by rememberSaveable { mutableIntStateOf(0) }
  var showAddFinanceDialog by remember { mutableStateOf(false) }
  var showAddBillingDialog by remember { mutableStateOf(false) }
  var editingBilling by remember { mutableStateOf<LocalStudentBillingEntity?>(null) }

  val canCreateFinance = SchoolPermissionPolicy.canCreateFinance(session.role)
  val canApproveFinance = SchoolPermissionPolicy.canApproveFinance(session.role)
  val canWriteBilling = SchoolPermissionPolicy.canWriteBillingProfiles(session.role)

  val incomeTotal = remember(roomBundle.financeRecords) { roomBundle.financeRecords.filter { it.type == "INCOME" }.sumOf { it.amountIqd } }
  val expenseTotal = remember(roomBundle.financeRecords) { roomBundle.financeRecords.filter { it.type == "EXPENSE" }.sumOf { it.amountIqd } }

  LazyColumn(
    modifier = Modifier.fillMaxSize().padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    item {
      BoxMaxWidth {
        SectionHeaderCard(
          title = "الإدارة المالية والأقساط",
          subtitle = "قيود الدينار العراقي واعتماد المدير + ملفات أقساط معزولة عن بيانات الطلاب الشخصية",
          icon = Icons.Filled.AccountBalanceWallet,
          actionLabel =
            when {
              selectedTab == 0 && canCreateFinance -> "قيد جديد"
              selectedTab == 1 && canWriteBilling -> "ملف قسط"
              else -> null
            },
          actionTag = "fin_add_button",
          onAction = {
            if (selectedTab == 0) showAddFinanceDialog = true else showAddBillingDialog = true
          },
        )
      }
    }

    item {
      BoxMaxWidth {
        TabRow(selectedTabIndex = selectedTab) {
          Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("القيود (${roomBundle.financeRecords.size})") })
          Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("أقساط الطلاب (${roomBundle.billingProfiles.size})") })
        }
      }
    }

    if (selectedTab == 0) {
      item {
        BoxMaxWidth {
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer), modifier = Modifier.weight(1f)) {
              Column(modifier = Modifier.padding(12.dp)) {
                Text("الإيرادات", style = MaterialTheme.typography.labelSmall)
                Text(formatIqd(incomeTotal), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
              }
            }
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer), modifier = Modifier.weight(1f)) {
              Column(modifier = Modifier.padding(12.dp)) {
                Text("المصروفات", style = MaterialTheme.typography.labelSmall)
                Text(formatIqd(expenseTotal), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
              }
            }
          }
        }
      }

      if (roomBundle.financeRecords.isEmpty()) {
        item {
          BoxMaxWidth {
            EmptyModuleCard(Icons.Filled.AccountBalanceWallet, "لا توجد قيود مالية", "يمكن للمحاسب تسجيل الإيرادات والمصروفات ويرفع المدير الاعتماد.")
          }
        }
      } else {
        items(roomBundle.financeRecords, key = { it.id }) { fin ->
          BoxMaxWidth {
            Card(modifier = Modifier.fillMaxWidth()) {
              Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                  Text("${if (fin.type == "INCOME") "إيراد" else "مصروف"} • ${fin.category}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                  Text(formatIqd(fin.amountIqd), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                }
                if (fin.description.isNotBlank()) Text(fin.description, style = MaterialTheme.typography.bodySmall)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                  Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    SyncStateBadge(fin.syncState, fin.version)
                    Text(if (fin.isApproved) "معتمد" else "غير معتمد", style = MaterialTheme.typography.labelSmall)
                  }
                  if (canApproveFinance && !fin.isApproved) {
                    Button(onClick = { viewModel.saveFinanceRecord(fin, fin.type, fin.amountIqd, fin.category, fin.description, approve = true) }) {
                      Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.padding(end = 4.dp))
                      Text("اعتماد")
                    }
                  }
                }
              }
            }
          }
        }
      }
    } else {
      if (roomBundle.billingProfiles.isEmpty()) {
        item {
          BoxMaxWidth {
            EmptyModuleCard(Icons.Filled.AccountBalanceWallet, "لا توجد ملفات أقساط", "تُحفظ هنا حالة الرسوم والأرصدة فقط لحماية خصوصية ملفات الطلاب.")
          }
        }
      } else {
        items(roomBundle.billingProfiles, key = { it.id }) { bp ->
          BoxMaxWidth {
            Card(modifier = Modifier.fillMaxWidth()) {
              Row(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                  Text("${bp.displayName} (${bp.gradeLabel})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                  Text("الحالة: ${bp.feeStatus}  |  المتبقي: ${formatIqd(bp.balanceIqd)}", style = MaterialTheme.typography.bodySmall)
                  SyncStateBadge(bp.syncState, bp.version)
                }
                if (canWriteBilling) {
                  IconButton(onClick = { editingBilling = bp }) { Icon(Icons.Filled.Edit, contentDescription = "تعديل القسط") }
                }
              }
            }
          }
        }
      }
    }
  }

  if (showAddFinanceDialog) {
    FinanceFormDialog(
      onDismiss = { showAddFinanceDialog = false },
      onSave = { type, amount, cat, desc ->
        viewModel.saveFinanceRecord(null, type, amount, cat, desc, approve = false)
        showAddFinanceDialog = false
      },
    )
  }

  if (showAddBillingDialog || editingBilling != null) {
    BillingFormDialog(
      existing = editingBilling,
      onDismiss = {
        showAddBillingDialog = false
        editingBilling = null
      },
      onSave = { sid, name, grade, status, bal ->
        viewModel.saveBillingProfile(editingBilling, sid, name, grade, status, bal)
        showAddBillingDialog = false
        editingBilling = null
      },
    )
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EduModuleScreen(
  session: TenantSessionState.Assigned,
  uiState: SchoolAppUiState,
  roomBundle: SchoolRoomBundle,
  viewModel: SchoolViewModel,
) {
  var selectedType by rememberSaveable { mutableStateOf("ALL") }
  var showCreateDialog by remember { mutableStateOf(false) }
  var editingEdu by remember { mutableStateOf<LocalEduMaterialEntity?>(null) }

  val canWrite = SchoolPermissionPolicy.canWriteEdu(session.role)
  val filtered =
    remember(roomBundle.eduMaterials, selectedType) {
      roomBundle.eduMaterials.filter { selectedType == "ALL" || it.materialType == selectedType }
    }

  LazyColumn(
    modifier = Modifier.fillMaxSize().padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    item {
      BoxMaxWidth {
        SectionHeaderCard(
          title = "المحتوى التعليمي (${filtered.size})",
          subtitle = "خطط الدروس، الواجبات، الملخصات، وبنك الأسئلة المحددة بالصف والمادة",
          icon = Icons.AutoMirrored.Filled.MenuBook,
          actionLabel = if (canWrite) "إضافة محتوى" else null,
          actionTag = "edu_add_button",
          onAction = { showCreateDialog = true },
        )
      }
    }

    item {
      BoxMaxWidth {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          listOf("ALL" to "الكل", "LESSON_PLAN" to "خطة درس", "HOMEWORK" to "واجب", "STUDY_GUIDE" to "ملخص", "EXAM_BANK" to "أسئلة").forEach { (code, label) ->
            FilterChip(selected = selectedType == code, onClick = { selectedType = code }, label = { Text(label) })
          }
        }
      }
    }

    if (filtered.isEmpty()) {
      item {
        BoxMaxWidth {
          EmptyModuleCard(Icons.AutoMirrored.Filled.MenuBook, "لا يوجد محتوى تعليمي بعد", "أضف خطة درس أو واجب بيتي للصف والمادة المحددة.")
        }
      }
    } else {
      items(filtered, key = { it.id }) { mat ->
        BoxMaxWidth {
          Card(modifier = Modifier.fillMaxWidth()) {
            Row(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
              Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(mat.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text("${mat.materialType} • ${mat.subject} • الصف: ${mat.classId}${if (mat.isSchoolWide) " (عام)" else ""}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                if (mat.body.isNotBlank()) Text(mat.body, style = MaterialTheme.typography.bodySmall, maxLines = 3)
                SyncStateBadge(mat.syncState, mat.version)
              }
              if (canWrite) {
                IconButton(onClick = { editingEdu = mat }) { Icon(Icons.Filled.Edit, contentDescription = "تعديل المحتوى") }
              }
            }
          }
        }
      }
    }
  }

  if (showCreateDialog || editingEdu != null) {
    EduFormDialog(
      existing = editingEdu,
      role = session.role,
      classIds = roomBundle.classes.map { it.classId },
      subjects = uiState.catalogSubjects,
      onDismiss = {
        showCreateDialog = false
        editingEdu = null
      },
      onSave = { cid, subj, type, title, body, schoolWide, status ->
        viewModel.saveEduMaterial(editingEdu, cid, subj, type, title, body, schoolWide, status)
        showCreateDialog = false
        editingEdu = null
      },
    )
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CalendarEventDialog(
  existing: LocalCalendarEventEntity?,
  role: SchoolRole,
  classIds: List<String>,
  onDismiss: () -> Unit,
  onSave: (String, String, String, String, String) -> Unit,
) {
  val today = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
  var title by remember { mutableStateOf(existing?.title ?: "") }
  var eventType by remember { mutableStateOf(existing?.eventType ?: "CLASS_SESSION") }
  var dateIso by remember { mutableStateOf(existing?.dateIso ?: today) }
  var timeSlot by remember { mutableStateOf(existing?.timeSlot ?: "09:00") }
  var classId by remember { mutableStateOf(existing?.classId ?: classIds.firstOrNull() ?: "ALL") }
  val allowedTypes =
    if (role == SchoolRole.TEACHER) listOf("CLASS_SESSION", "EXAM")
    else listOf("ACADEMIC_EVENT", "EXAM", "HOLIDAY", "CLASS_SESSION", "MEETING")

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(if (existing == null) "إضافة حدث للتقويم" else "تعديل الحدث") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("العنوان") }, singleLine = true)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          allowedTypes.forEach { t -> FilterChip(selected = eventType == t, onClick = { eventType = t }, label = { Text(t) }) }
        }
        OutlinedTextField(value = dateIso, onValueChange = { dateIso = it }, label = { Text("التاريخ (YYYY-MM-DD)") }, singleLine = true)
        OutlinedTextField(value = timeSlot, onValueChange = { timeSlot = it }, label = { Text("الوقت") }, singleLine = true)
        OutlinedTextField(value = classId, onValueChange = { classId = it }, label = { Text("الصف (أو ALL)") }, singleLine = true)
      }
    },
    confirmButton = { Button(onClick = { onSave(title, eventType, dateIso, timeSlot, classId) }) { Text("حفظ") } },
    dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
  )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FinanceFormDialog(onDismiss: () -> Unit, onSave: (String, Double, String, String) -> Unit) {
  var type by remember { mutableStateOf("INCOME") }
  var amount by remember { mutableStateOf("250000") }
  var category by remember { mutableStateOf("أقساط") }
  var desc by remember { mutableStateOf("") }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("قيد مالي جديد (دينار عراقي)") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          FilterChip(selected = type == "INCOME", onClick = { type = "INCOME" }, label = { Text("إيراد") })
          FilterChip(selected = type == "EXPENSE", onClick = { type = "EXPENSE" }, label = { Text("مصروف") })
        }
        OutlinedTextField(value = amount, onValueChange = { amount = it }, label = { Text("المبلغ (د.ع)") }, singleLine = true)
        OutlinedTextField(value = category, onValueChange = { category = it }, label = { Text("البند / التصنيف") }, singleLine = true)
        OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("الوصف") })
      }
    },
    confirmButton = { Button(onClick = { onSave(type, amount.toDoubleOrNull() ?: 0.0, category, desc) }) { Text("حفظ") } },
    dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
  )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BillingFormDialog(
  existing: LocalStudentBillingEntity?,
  onDismiss: () -> Unit,
  onSave: (String, String, String, String, Double) -> Unit,
) {
  var sid by remember { mutableStateOf(existing?.studentId ?: "") }
  var name by remember { mutableStateOf(existing?.displayName ?: "") }
  var grade by remember { mutableStateOf(existing?.gradeLabel ?: "السادس") }
  var feeStatus by remember { mutableStateOf(existing?.feeStatus ?: "PARTIAL") }
  var balance by remember { mutableStateOf(existing?.balanceIqd?.toLong()?.toString() ?: "0") }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(if (existing == null) "ملف قسط طالب" else "تحديث قسط الطالب") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        if (existing == null) OutlinedTextField(value = sid, onValueChange = { sid = it }, label = { Text("معرّف القسط (اختياري)") }, singleLine = true)
        OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("الاسم العرضي") }, singleLine = true)
        OutlinedTextField(value = grade, onValueChange = { grade = it }, label = { Text("المرحلة") }, singleLine = true)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          listOf("PAID", "PARTIAL", "UNPAID", "EXEMPT").forEach { st ->
            FilterChip(selected = feeStatus == st, onClick = { feeStatus = st }, label = { Text(st) })
          }
        }
        OutlinedTextField(value = balance, onValueChange = { balance = it }, label = { Text("الرصيد المتبقي (د.ع)") }, singleLine = true)
      }
    },
    confirmButton = { Button(onClick = { onSave(sid, name, grade, feeStatus, balance.toDoubleOrNull() ?: 0.0) }) { Text("حفظ") } },
    dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
  )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EduFormDialog(
  existing: LocalEduMaterialEntity?,
  role: SchoolRole,
  classIds: List<String>,
  subjects: List<String>,
  onDismiss: () -> Unit,
  onSave: (String, String, String, String, String, Boolean, String) -> Unit,
) {
  var classId by remember { mutableStateOf(existing?.classId ?: classIds.firstOrNull() ?: "grade6_a") }
  var subject by remember { mutableStateOf(existing?.subject ?: subjects.firstOrNull() ?: "الرياضيات") }
  var materialType by remember { mutableStateOf(existing?.materialType ?: "LESSON_PLAN") }
  var title by remember { mutableStateOf(existing?.title ?: "") }
  var body by remember { mutableStateOf(existing?.body ?: "") }
  var isSchoolWide by remember { mutableStateOf(existing?.isSchoolWide ?: false) }
  var status by remember { mutableStateOf(existing?.status ?: "PUBLISHED") }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(if (existing == null) "محتوى تعليمي جديد" else "تحديث المحتوى التعليمي") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("العنوان") }, singleLine = true)
        OutlinedTextField(value = classId, onValueChange = { classId = it }, label = { Text("الصف") }, singleLine = true, enabled = existing == null)
        OutlinedTextField(value = subject, onValueChange = { subject = it }, label = { Text("المادة") }, singleLine = true, enabled = existing == null)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          listOf("LESSON_PLAN", "HOMEWORK", "STUDY_GUIDE", "EXAM_BANK").forEach { t ->
            FilterChip(selected = materialType == t, onClick = { materialType = t }, label = { Text(t) })
          }
        }
        OutlinedTextField(value = body, onValueChange = { body = it }, label = { Text("المحتوى والتفاصيل") }, minLines = 3)
        if (role != SchoolRole.TEACHER) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Text("نشر على مستوى المدرسة")
            Switch(checked = isSchoolWide, onCheckedChange = { isSchoolWide = it })
          }
        }
      }
    },
    confirmButton = { Button(onClick = { onSave(classId, subject, materialType, title, body, isSchoolWide, status) }) { Text("حفظ") } },
    dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
  )
}
