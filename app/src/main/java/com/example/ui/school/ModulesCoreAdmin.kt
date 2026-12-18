package com.example.ui.school

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import com.example.data.local.LocalMemberEntity
import com.example.data.model.SchoolRole

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AdminModuleScreen(
  session: TenantSessionState.Assigned,
  uiState: SchoolAppUiState,
  roomBundle: SchoolRoomBundle,
  viewModel: SchoolViewModel,
) {
  var showAddClassDialog by remember { mutableStateOf(false) }
  var showAddSubjectDialog by remember { mutableStateOf(false) }
  var editingMember by remember { mutableStateOf<LocalMemberEntity?>(null) }
  var delegatingTechMember by remember { mutableStateOf<LocalMemberEntity?>(null) }

  var inviteEmail by rememberSaveable { mutableStateOf("") }
  var selectedInviteRole by rememberSaveable { mutableStateOf(SchoolRole.TEACHER) }
  var probeOtherSchoolId by rememberSaveable { mutableStateOf("school_other_beta") }

  val role = session.role
  val canManageClasses = SchoolPermissionPolicy.canManageClasses(role)
  val isPrincipal = role == SchoolRole.PRINCIPAL
  val canCreateInvite = isPrincipal || role == SchoolRole.TECH_ADMIN

  LazyColumn(
    modifier = Modifier.fillMaxSize().padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    item {
      BoxMaxWidth {
        SectionHeaderCard(
          title = "الإدارة والحوكمة (${session.membership.schoolId})",
          subtitle = "الأدوار الستة، الفهرس الأكاديمي، الدعوات، والتفويض المؤقت",
          icon = Icons.Filled.AdminPanelSettings,
        )
      }
    }

    item {
      BoxMaxWidth {
        Card(modifier = Modifier.fillMaxWidth()) {
          Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("ملف المدرسة المستقل", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text("الاسم: ${session.school?.name ?: "-"}  |  المحافظة: ${session.school?.governorate ?: "-"}", style = MaterialTheme.typography.bodySmall)
            Text("العام الدراسي: ${session.school?.academicYear ?: "-"}  |  عدد المدراء النشطين: ${session.school?.activePrincipalCount ?: 1}", style = MaterialTheme.typography.bodySmall)
            Text("الفهرس المعتمد — الصفوف: ${uiState.catalogClasses.size}  |  المواد: ${uiState.catalogSubjects.size}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            if (uiState.catalogSubjects.isNotEmpty()) {
              FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                uiState.catalogSubjects.forEach { subj -> AssistChip(onClick = {}, label = { Text(subj) }) }
              }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              if (canManageClasses) {
                OutlinedButton(onClick = { showAddClassDialog = true }, modifier = Modifier.testTag("adm_add_class_button")) {
                  Text("إضافة صف")
                }
              }
              if (isPrincipal || role == SchoolRole.VICE_PRINCIPAL) {
                OutlinedButton(onClick = { showAddSubjectDialog = true }, modifier = Modifier.testTag("adm_add_subject_button")) {
                  Text("إضافة مادة")
                }
              }
            }
          }
        }
      }
    }

    if (roomBundle.classes.isNotEmpty()) {
      item {
        BoxMaxWidth {
          Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
              Text("الصفوف المسجلة (${roomBundle.classes.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
              roomBundle.classes.forEach { c ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                  Text("${c.gradeName} - ${c.sectionName} (${c.classId})", style = MaterialTheme.typography.bodySmall)
                  SyncStateBadge(c.syncState, c.version)
                }
              }
            }
          }
        }
      }
    }

    if (canCreateInvite) {
      item {
        BoxMaxWidth {
          Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
              Text("دعوة زميل إلى المدرسة", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
              if (role == SchoolRole.TECH_ADMIN) {
                Text("ملاحظة: المسؤول التقني يحتاج تفويضاً زمنياً من المدير لإصدار الدعوات.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
              }
              OutlinedTextField(
                value = inviteEmail,
                onValueChange = { inviteEmail = it },
                label = { Text("البريد الإلكتروني في Google") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("adm_invite_email_input"),
              )
              FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SchoolRole.invitableRoles.forEach { r ->
                  FilterChip(
                    selected = selectedInviteRole == r,
                    onClick = { selectedInviteRole = r },
                    label = { Text(r.arabicLabel) },
                  )
                }
              }
              Button(
                onClick = { viewModel.createInvite(inviteEmail, selectedInviteRole) },
                enabled = !uiState.isBusy && inviteEmail.contains("@"),
                modifier = Modifier.fillMaxWidth().testTag("adm_create_invite_button"),
              ) {
                Text("إنشاء رمز دعوة (${selectedInviteRole.arabicLabel})")
              }
              uiState.lastInviteCode?.let { code ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                  Text(
                    text = "آخر رمز دعوة: $code — المعرّف: ${session.membership.schoolId}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(12.dp),
                  )
                }
              }
            }
          }
        }
      }
    }

    if (roomBundle.members.isNotEmpty()) {
      item {
        BoxMaxWidth {
          Text("أعضاء المدرسة (${roomBundle.members.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        }
      }
      items(roomBundle.members, key = { it.id }) { m ->
        BoxMaxWidth {
          val mRole = SchoolRole.fromWire(m.role)
          Card(modifier = Modifier.fillMaxWidth()) {
            Row(
              modifier = Modifier.fillMaxWidth().padding(14.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("${mRole.arabicLabel} (${m.uid.take(10)}...)", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text(
                  "الحالة: ${if (m.isActive) "نشط" else "معلق"} | الصفوف: ${m.assignedClassIdsCsv.ifBlank { "-" }} | المواد: ${m.assignedSubjectsCsv.ifBlank { "-" }}",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              if (isPrincipal) {
                Row {
                  if (mRole == SchoolRole.TECH_ADMIN) {
                    IconButton(onClick = { delegatingTechMember = m }) {
                      Icon(Icons.Filled.Timer, contentDescription = "تفويض تقني مؤقت")
                    }
                  }
                  IconButton(onClick = { editingMember = m }) {
                    Icon(Icons.Filled.Edit, contentDescription = "تعديل العضو")
                  }
                }
              }
            }
          }
        }
      }
    }

    item {
      BoxMaxWidth {
        Card(modifier = Modifier.fillMaxWidth()) {
          Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              Icon(Icons.Filled.Security, contentDescription = "اختبار العزل الأمني", tint = MaterialTheme.colorScheme.primary)
              Text("اختبار عزل المدارس من الخادم", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            }
            OutlinedTextField(
              value = probeOtherSchoolId,
              onValueChange = { probeOtherSchoolId = it },
              label = { Text("معرّف مدرسة أخرى للفحص") },
              singleLine = true,
              modifier = Modifier.fillMaxWidth().testTag("adm_probe_school_input"),
            )
            OutlinedButton(
              onClick = { viewModel.probeIsolation(probeOtherSchoolId) },
              enabled = !uiState.isBusy,
              modifier = Modifier.fillMaxWidth().testTag("adm_probe_isolation_button"),
            ) {
              Text("محاولة قراءة طلاب المدرسة الأخرى")
            }
            uiState.isolationResultMessage?.let { msg ->
              val bg = if (uiState.isolationVerified == true) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.errorContainer
              Card(colors = CardDefaults.cardColors(containerColor = bg), modifier = Modifier.fillMaxWidth()) {
                Text(msg, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp))
              }
            }
          }
        }
      }
    }
  }

  if (showAddClassDialog) {
    AddClassDialog(
      onDismiss = { showAddClassDialog = false },
      onSave = { id, grade, sec ->
        viewModel.addClass(id, grade, sec)
        showAddClassDialog = false
      },
    )
  }

  if (showAddSubjectDialog) {
    AddSubjectDialog(
      onDismiss = { showAddSubjectDialog = false },
      onSave = { subj ->
        viewModel.addSubject(subj)
        showAddSubjectDialog = false
      },
    )
  }

  editingMember?.let { member ->
    EditMemberDialog(
      member = member,
      availableClasses = (roomBundle.classes.map { it.classId } + uiState.catalogClasses).distinct(),
      availableSubjects = uiState.catalogSubjects,
      onDismiss = { editingMember = null },
      onSave = { r, active, classes, subjects ->
        viewModel.updateMember(member, r, active, classes, subjects)
        editingMember = null
      },
    )
  }

  delegatingTechMember?.let { tech ->
    TechDelegationDialog(
      techUid = tech.uid,
      onDismiss = { delegatingTechMember = null },
      onGrant = { scopes, hrs ->
        viewModel.grantDelegation(tech.uid, scopes, hrs)
        delegatingTechMember = null
      },
    )
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TeachersModuleScreen(session: TenantSessionState.Assigned, roomBundle: SchoolRoomBundle) {
  val teachers = remember(roomBundle.members) { roomBundle.members.filter { it.role == SchoolRole.TEACHER.name } }

  LazyColumn(
    modifier = Modifier.fillMaxSize().padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    item {
      BoxMaxWidth {
        SectionHeaderCard(
          title = "الهيئة التدريسية (نطاق التدريس)",
          subtitle = "الصفوف والمواد المكلّف بها المعلمون — بدون موارد بشرية أو رواتب أو إجازات",
          icon = Icons.Filled.Badge,
        )
      }
    }

    if (teachers.isEmpty()) {
      item {
        BoxMaxWidth {
          EmptyModuleCard(
            icon = Icons.Filled.Badge,
            title = "لا يوجد معلمون مسجلون بعد",
            message = "قم بدعوة معلم من قسم الإدارة ثم حدد صفوفه ومواده التدريسية.",
          )
        }
      }
    } else {
      items(teachers, key = { it.id }) { t ->
        val classes = t.assignedClassIdsCsv.split(",").filter { it.isNotBlank() }
        val subjects = t.assignedSubjectsCsv.split(",").filter { it.isNotBlank() }
        val gradeCount = roomBundle.grades.count { it.teacherUid == t.uid }
        val eduCount = roomBundle.eduMaterials.count { it.teacherUid == t.uid }

        BoxMaxWidth {
          Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("المعلم: ${t.uid.take(12)}...", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(if (t.isActive) "نشط" else "معلق", color = if (t.isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
              }
              Text("الدرجات المسجلة: $gradeCount  |  المواد التعليمية: $eduCount", style = MaterialTheme.typography.bodySmall)
              if (classes.isNotEmpty()) {
                Text("الصفوف المكلّف بها:", style = MaterialTheme.typography.labelSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                  classes.forEach { AssistChip(onClick = {}, label = { Text(it) }) }
                }
              }
              if (subjects.isNotEmpty()) {
                Text("المواد التدريسية:", style = MaterialTheme.typography.labelSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                  subjects.forEach { AssistChip(onClick = {}, label = { Text(it) }) }
                }
              }
            }
          }
        }
      }
    }

    item {
      BoxMaxWidth {
        Text(
          text = "الدور الحالي: ${session.role.arabicLabel} • التعيينات والتكليفات تتحكم مباشرة بصلاحيات Firestore وRoom.",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
  }
}

@Composable
fun BoxMaxWidth(content: @Composable () -> Unit) {
  Column(modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth()) { content() }
}

@Composable
private fun AddClassDialog(onDismiss: () -> Unit, onSave: (String, String, String) -> Unit) {
  var id by remember { mutableStateOf("grade6_a") }
  var grade by remember { mutableStateOf("السادس الإعدادي") }
  var section by remember { mutableStateOf("أ") }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("إضافة صف دراسي جديد") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        OutlinedTextField(value = id, onValueChange = { id = it }, label = { Text("Class ID (إنكليزي)") }, singleLine = true)
        OutlinedTextField(value = grade, onValueChange = { grade = it }, label = { Text("المرحلة / الصف") }, singleLine = true)
        OutlinedTextField(value = section, onValueChange = { section = it }, label = { Text("الشعبة") }, singleLine = true)
      }
    },
    confirmButton = { Button(onClick = { onSave(id, grade, section) }) { Text("حفظ") } },
    dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
  )
}

@Composable
private fun AddSubjectDialog(onDismiss: () -> Unit, onSave: (String) -> Unit) {
  var subject by remember { mutableStateOf("") }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("إضافة مادة إلى الفهرس") },
    text = { OutlinedTextField(value = subject, onValueChange = { subject = it }, label = { Text("اسم المادة (مثال: الرياضيات)") }, singleLine = true) },
    confirmButton = { Button(onClick = { if (subject.isNotBlank()) onSave(subject) }) { Text("إضافة") } },
    dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
  )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditMemberDialog(
  member: LocalMemberEntity,
  availableClasses: List<String>,
  availableSubjects: List<String>,
  onDismiss: () -> Unit,
  onSave: (SchoolRole, Boolean, List<String>, List<String>) -> Unit,
) {
  var role by remember { mutableStateOf(SchoolRole.fromWire(member.role)) }
  var isActive by remember { mutableStateOf(member.isActive) }
  var selectedClasses by remember { mutableStateOf(member.assignedClassIdsCsv.split(",").filter { it.isNotBlank() }.toSet()) }
  var selectedSubjects by remember { mutableStateOf(member.assignedSubjectsCsv.split(",").filter { it.isNotBlank() }.toSet()) }
  var manualSubject by remember { mutableStateOf("") }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("إدارة صلاحيات العضو") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
          Text("الحساب نشط")
          Switch(checked = isActive, onCheckedChange = { isActive = it })
        }
        Text("الدور:", style = MaterialTheme.typography.labelMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          SchoolRole.invitableRoles.forEach { r ->
            FilterChip(selected = role == r, onClick = { role = r }, label = { Text(r.arabicLabel) })
          }
        }
        if (availableClasses.isNotEmpty()) {
          Text("الصفوف المسموحة:", style = MaterialTheme.typography.labelMedium)
          FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            availableClasses.forEach { c ->
              FilterChip(
                selected = c in selectedClasses,
                onClick = { selectedClasses = if (c in selectedClasses) selectedClasses - c else selectedClasses + c },
                label = { Text(c) },
              )
            }
          }
        }
        if (availableSubjects.isNotEmpty()) {
          Text("المواد المسموحة:", style = MaterialTheme.typography.labelMedium)
          FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            availableSubjects.forEach { s ->
              FilterChip(
                selected = s in selectedSubjects,
                onClick = { selectedSubjects = if (s in selectedSubjects) selectedSubjects - s else selectedSubjects + s },
                label = { Text(s) },
              )
            }
          }
        } else {
          OutlinedTextField(value = manualSubject, onValueChange = { manualSubject = it }, label = { Text("مواد إضافية (مفصولة بفاصلة)") }, singleLine = true)
        }
      }
    },
    confirmButton = {
      Button(onClick = {
        val extras = manualSubject.split(",").map { it.trim() }.filter { it.isNotBlank() }
        onSave(role, isActive, selectedClasses.toList(), (selectedSubjects + extras).toList())
      }) { Text("حفظ") }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
  )
}

@Composable
private fun TechDelegationDialog(techUid: String, onDismiss: () -> Unit, onGrant: (List<String>, Int) -> Unit) {
  var allowInvites by remember { mutableStateOf(true) }
  var allowCatalog by remember { mutableStateOf(false) }
  var hours by remember { mutableStateOf("24") }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("تفويض تقني مؤقت (${techUid.take(8)})") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Checkbox(checked = allowInvites, onCheckedChange = { allowInvites = it })
          Text("إدارة الدعوات (INVITES)")
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
          Checkbox(checked = allowCatalog, onCheckedChange = { allowCatalog = it })
          Text("إدارة الفهرس (CATALOG)")
        }
        Spacer(Modifier.height(4.dp))
        OutlinedTextField(value = hours, onValueChange = { hours = it }, label = { Text("المدة بالساعات (1-72)") }, singleLine = true)
      }
    },
    confirmButton = {
      Button(onClick = {
        val scopes = buildList {
          if (allowInvites) add("INVITES")
          if (allowCatalog) add("CATALOG")
        }
        if (scopes.isNotEmpty()) onGrant(scopes, hours.toIntOrNull()?.coerceIn(1, 72) ?: 24)
      }) { Text("تفعيل التفويض") }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
  )
}
