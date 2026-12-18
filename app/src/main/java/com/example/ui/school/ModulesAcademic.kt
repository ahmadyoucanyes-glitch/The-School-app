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
import androidx.compose.material.icons.automirrored.filled.FactCheck
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Grade
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import com.example.data.local.LocalAttendanceEntity
import com.example.data.local.LocalGradeEntity
import com.example.data.local.LocalStudentEntity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StudentsModuleScreen(
  session: TenantSessionState.Assigned,
  roomBundle: SchoolRoomBundle,
  viewModel: SchoolViewModel,
) {
  var searchQuery by rememberSaveable { mutableStateOf("") }
  var selectedClassFilter by rememberSaveable { mutableStateOf("ALL") }
  var editingStudent by remember { mutableStateOf<LocalStudentEntity?>(null) }
  var showCreateDialog by remember { mutableStateOf(false) }

  val canWrite = SchoolPermissionPolicy.canWriteStudents(session.role)
  val classIds = remember(roomBundle.classes) { roomBundle.classes.map { it.classId } }
  val filtered =
    remember(roomBundle.students, searchQuery, selectedClassFilter) {
      roomBundle.students.filter { s ->
        val matchesClass = selectedClassFilter == "ALL" || s.classId == selectedClassFilter
        val matchesQuery = searchQuery.isBlank() || s.fullName.contains(searchQuery, ignoreCase = true)
        matchesClass && matchesQuery
      }
    }

  LazyColumn(
    modifier = Modifier.fillMaxSize().padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    item {
      BoxMaxWidth {
        SectionHeaderCard(
          title = "إدارة الطلاب (${roomBundle.students.size})",
          subtitle = "سجلات الطلاب مع عزل المحاسبين وحفظ محلي غير قابل للضياع",
          icon = Icons.Filled.Groups,
          actionLabel = if (canWrite) "إضافة طالب" else null,
          actionTag = "std_add_button",
          onAction = { showCreateDialog = true },
        )
      }
    }

    item {
      BoxMaxWidth {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            label = { Text("بحث باسم الطالب") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("std_search_input"),
          )
          if (classIds.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              FilterChip(selected = selectedClassFilter == "ALL", onClick = { selectedClassFilter = "ALL" }, label = { Text("كل الصفوف") })
              classIds.forEach { cid ->
                FilterChip(selected = selectedClassFilter == cid, onClick = { selectedClassFilter = cid }, label = { Text(cid) })
              }
            }
          }
        }
      }
    }

    if (filtered.isEmpty()) {
      item {
        BoxMaxWidth {
          EmptyModuleCard(
            icon = Icons.Filled.Groups,
            title = "لا توجد سجلات طلاب مطابقة",
            message = "أضف صفاً من الإدارة ثم سجّل الطلاب — ستبقى البيانات محفوظة حتى بدون إنترنت.",
          )
        }
      }
    } else {
      items(filtered, key = { it.id }) { stu ->
        BoxMaxWidth {
          Card(modifier = Modifier.fillMaxWidth()) {
            Row(
              modifier = Modifier.fillMaxWidth().padding(14.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stu.fullName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text("الصف: ${stu.classId}  |  الحالة: ${if (stu.status == "ARCHIVED") "مؤرشف" else "نشط"}", style = MaterialTheme.typography.bodySmall)
                SyncStateBadge(stu.syncState, stu.version)
              }
              if (canWrite) {
                IconButton(onClick = { editingStudent = stu }) {
                  Icon(Icons.Filled.Edit, contentDescription = "تعديل الطالب")
                }
              }
            }
          }
        }
      }
    }
  }

  if (showCreateDialog) {
    StudentFormDialog(
      existing = null,
      availableClasses = classIds,
      onDismiss = { showCreateDialog = false },
      onSave = { name, classId, status ->
        viewModel.saveStudent(null, name, classId, status)
        showCreateDialog = false
      },
    )
  }

  editingStudent?.let { stu ->
    StudentFormDialog(
      existing = stu,
      availableClasses = classIds,
      onDismiss = { editingStudent = null },
      onSave = { name, classId, status ->
        viewModel.saveStudent(stu, name, classId, status)
        editingStudent = null
      },
    )
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AttendanceModuleScreen(
  session: TenantSessionState.Assigned,
  roomBundle: SchoolRoomBundle,
  viewModel: SchoolViewModel,
) {
  val today = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
  var dateIso by rememberSaveable { mutableStateOf(today) }
  var selectedClass by rememberSaveable { mutableStateOf(roomBundle.classes.firstOrNull()?.classId ?: "grade6_a") }

  val canRecord = SchoolPermissionPolicy.canRecordAttendance(session.role)
  val activeStudents =
    remember(roomBundle.students, selectedClass) {
      roomBundle.students.filter { it.status == "ACTIVE" && (selectedClass.isBlank() || it.classId == selectedClass) }
    }
  val attendanceMap =
    remember(roomBundle.attendance, dateIso) {
      roomBundle.attendance.filter { it.dateIso == dateIso }.associateBy { it.studentId }
    }

  LazyColumn(
    modifier = Modifier.fillMaxSize().padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    item {
      BoxMaxWidth {
        SectionHeaderCard(
          title = "حضور وغياب الطلاب فقط",
          subtitle = "متابعة الحضور اليومي للصفوف دون حضور الكوادر",
          icon = Icons.AutoMirrored.Filled.FactCheck,
        )
      }
    }

    item {
      BoxMaxWidth {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedTextField(
            value = dateIso,
            onValueChange = { dateIso = it },
            label = { Text("التاريخ (YYYY-MM-DD)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("att_date_input"),
          )
          if (roomBundle.classes.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              roomBundle.classes.forEach { c ->
                FilterChip(selected = selectedClass == c.classId, onClick = { selectedClass = c.classId }, label = { Text(c.classId) })
              }
            }
          }
        }
      }
    }

    if (activeStudents.isEmpty()) {
      item {
        BoxMaxWidth {
          EmptyModuleCard(
            icon = Icons.AutoMirrored.Filled.FactCheck,
            title = "لا يوجد طلاب نشطون في هذا الصف",
            message = "اختر صفاً آخر أو أضف طلاباً أولاً.",
          )
        }
      }
    } else {
      items(activeStudents, key = { it.id }) { stu ->
        val record: LocalAttendanceEntity? = attendanceMap[stu.id]
        val currentState = record?.state ?: "غير مسجل"
        BoxMaxWidth {
          Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("${stu.fullName} (${stu.classId})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                if (record != null) SyncStateBadge(record.syncState, record.version)
              }
              Text("الحالة المسجلة ليوم $dateIso: $currentState", style = MaterialTheme.typography.bodySmall)
              if (canRecord) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                  listOf("PRESENT" to "حاضر", "ABSENT" to "غائب", "EXCUSED" to "مجاز", "LATE" to "متأخر").forEach { (code, label) ->
                    FilterChip(
                      selected = record?.state == code,
                      onClick = { viewModel.recordAttendance(record, stu.id, stu.fullName, stu.classId, dateIso, code) },
                      label = { Text(label) },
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
}

@Composable
fun GradesModuleScreen(
  session: TenantSessionState.Assigned,
  uiState: SchoolAppUiState,
  roomBundle: SchoolRoomBundle,
  viewModel: SchoolViewModel,
) {
  var showCreateDialog by remember { mutableStateOf(false) }
  var editingGrade by remember { mutableStateOf<LocalGradeEntity?>(null) }
  var reviewingGrade by remember { mutableStateOf<LocalGradeEntity?>(null) }

  val canCreate = SchoolPermissionPolicy.canCreateGrades(session.role)
  val canApprove = SchoolPermissionPolicy.canApproveGrades(session.role)
  val canReview = SchoolPermissionPolicy.canReviewGrades(session.role)

  LazyColumn(
    modifier = Modifier.fillMaxSize().padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    item {
      BoxMaxWidth {
        SectionHeaderCard(
          title = "الدرجات والنتائج (${roomBundle.grades.size})",
          subtitle = "المعلم يدخل الدرجة، المعاون يراجع، والمدير يعتمد نهائياً",
          icon = Icons.Filled.Grade,
          actionLabel = if (canCreate) "إضافة درجة" else null,
          actionTag = "grd_add_button",
          onAction = { showCreateDialog = true },
        )
      }
    }

    if (roomBundle.grades.isEmpty()) {
      item {
        BoxMaxWidth {
          EmptyModuleCard(
            icon = Icons.Filled.Grade,
            title = "سجل الدرجات فارغ",
            message = "يمكن للمعلم أو المدير إدخال درجات الطلاب ومراجعتها واعتمادها.",
          )
        }
      }
    } else {
      items(roomBundle.grades, key = { it.id }) { g ->
        BoxMaxWidth {
          Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("${g.studentName} — ${g.subject}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text("${g.score} / 100", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
              }
              Text("الصف: ${g.classId}  |  الاعتماد: ${if (g.isApproved) "معتمدة من المدير" else "بانتظار الاعتماد"}", style = MaterialTheme.typography.bodySmall)
              if (g.reviewNote.isNotBlank()) {
                Text("ملاحظة المراجعة: ${g.reviewNote}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
              }
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                SyncStateBadge(g.syncState, g.version)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                  if (canCreate && !g.isApproved) {
                    OutlinedButton(onClick = { editingGrade = g }) { Text("تعديل") }
                  }
                  if (canReview) {
                    OutlinedButton(onClick = { reviewingGrade = g }) { Text("ملاحظة") }
                  }
                  if (canApprove && !g.isApproved) {
                    Button(onClick = { viewModel.saveGrade(g, g.studentId, g.studentName, g.classId, g.subject, g.score, approve = true, reviewNote = g.reviewNote) }) {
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
    }
  }

  if (showCreateDialog) {
    GradeFormDialog(
      existing = null,
      students = roomBundle.students,
      subjects = uiState.catalogSubjects,
      onDismiss = { showCreateDialog = false },
      onSave = { stuId, stuName, cid, subj, score, note ->
        viewModel.saveGrade(null, stuId, stuName, cid, subj, score, approve = false, reviewNote = note)
        showCreateDialog = false
      },
    )
  }

  editingGrade?.let { g ->
    GradeFormDialog(
      existing = g,
      students = roomBundle.students,
      subjects = uiState.catalogSubjects,
      onDismiss = { editingGrade = null },
      onSave = { stuId, stuName, cid, subj, score, note ->
        viewModel.saveGrade(g, stuId, stuName, cid, subj, score, approve = false, reviewNote = note)
        editingGrade = null
      },
    )
  }

  reviewingGrade?.let { g ->
    var note by remember { mutableStateOf(g.reviewNote) }
    AlertDialog(
      onDismissRequest = { reviewingGrade = null },
      title = { Text("ملاحظة المعاون الأكاديمية") },
      text = { OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("الملاحظة") }) },
      confirmButton = {
        Button(onClick = {
          viewModel.saveGrade(g, g.studentId, g.studentName, g.classId, g.subject, g.score, approve = false, reviewNote = note)
          reviewingGrade = null
        }) { Text("حفظ") }
      },
      dismissButton = { TextButton(onClick = { reviewingGrade = null }) { Text("إلغاء") } },
    )
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StudentFormDialog(
  existing: LocalStudentEntity?,
  availableClasses: List<String>,
  onDismiss: () -> Unit,
  onSave: (String, String, String) -> Unit,
) {
  var fullName by remember { mutableStateOf(existing?.fullName ?: "") }
  var classId by remember { mutableStateOf(existing?.classId ?: availableClasses.firstOrNull() ?: "grade6_a") }
  var status by remember { mutableStateOf(existing?.status ?: "ACTIVE") }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(if (existing == null) "تسجيل طالب جديد" else "تحديث بيانات الطالب") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        OutlinedTextField(value = fullName, onValueChange = { fullName = it }, label = { Text("اسم الطالب الكامل") }, singleLine = true)
        OutlinedTextField(value = classId, onValueChange = { classId = it }, label = { Text("معرّف الصف") }, singleLine = true)
        if (availableClasses.isNotEmpty()) {
          FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            availableClasses.forEach { cid -> FilterChip(selected = classId == cid, onClick = { classId = cid }, label = { Text(cid) }) }
          }
        }
        if (existing != null) {
          FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = status == "ACTIVE", onClick = { status = "ACTIVE" }, label = { Text("نشط") })
            FilterChip(selected = status == "ARCHIVED", onClick = { status = "ARCHIVED" }, label = { Text("مؤرشف") })
          }
        }
      }
    },
    confirmButton = { Button(onClick = { onSave(fullName, classId, status) }) { Text("حفظ") } },
    dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
  )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GradeFormDialog(
  existing: LocalGradeEntity?,
  students: List<LocalStudentEntity>,
  subjects: List<String>,
  onDismiss: () -> Unit,
  onSave: (String, String, String, String, Double, String) -> Unit,
) {
  var selectedStudent by remember { mutableStateOf(students.firstOrNull { it.id == existing?.studentId } ?: students.firstOrNull()) }
  var manualStuName by remember { mutableStateOf(existing?.studentName ?: "") }
  var manualClassId by remember { mutableStateOf(existing?.classId ?: "grade6_a") }
  var subject by remember { mutableStateOf(existing?.subject ?: subjects.firstOrNull() ?: "الرياضيات") }
  var scoreText by remember { mutableStateOf(existing?.score?.toString() ?: "85") }
  var note by remember { mutableStateOf(existing?.reviewNote ?: "") }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(if (existing == null) "إضافة درجة طالب" else "تعديل درجة الطالب") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        if (existing == null && students.isNotEmpty()) {
          Text("اختر الطالب:", style = MaterialTheme.typography.labelSmall)
          FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            students.take(6).forEach { s ->
              FilterChip(selected = selectedStudent?.id == s.id, onClick = { selectedStudent = s }, label = { Text(s.fullName) })
            }
          }
        } else {
          OutlinedTextField(value = manualStuName, onValueChange = { manualStuName = it }, label = { Text("اسم الطالب") }, singleLine = true, enabled = existing == null)
          OutlinedTextField(value = manualClassId, onValueChange = { manualClassId = it }, label = { Text("الصف") }, singleLine = true, enabled = existing == null)
        }
        OutlinedTextField(value = subject, onValueChange = { subject = it }, label = { Text("المادة") }, singleLine = true, enabled = existing == null)
        if (existing == null && subjects.isNotEmpty()) {
          FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            subjects.forEach { s -> FilterChip(selected = subject == s, onClick = { subject = s }, label = { Text(s) }) }
          }
        }
        OutlinedTextField(value = scoreText, onValueChange = { scoreText = it }, label = { Text("الدرجة (0 - 100)") }, singleLine = true)
        OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("ملاحظة (اختياري)") }, singleLine = true)
      }
    },
    confirmButton = {
      Button(onClick = {
        val stuId = existing?.studentId ?: selectedStudent?.id ?: "stu_manual"
        val stuName = existing?.studentName ?: selectedStudent?.fullName ?: manualStuName.ifBlank { "طالب" }
        val cid = existing?.classId ?: selectedStudent?.classId ?: manualClassId
        val sc = scoreText.toDoubleOrNull()?.coerceIn(0.0, 100.0) ?: 0.0
        onSave(stuId, stuName, cid, subject, sc, note)
      }) { Text("حفظ") }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
  )
}
