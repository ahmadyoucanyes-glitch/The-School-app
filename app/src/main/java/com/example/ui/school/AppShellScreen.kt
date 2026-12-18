package com.example.ui.school

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AddBusiness
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.MailOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.School
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.rbac.SchoolPermissionPolicy
import com.example.core.rbac.SchoolSection
import com.example.ui.auth.signOut

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppShellScreen(
  viewModel: SchoolViewModel,
  onSignedOut: () -> Unit,
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val roomBundle by viewModel.roomBundle.collectAsStateWithLifecycle()
  val syncTelemetry by viewModel.syncTelemetry.collectAsStateWithLifecycle()
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val credentialManager = remember(context) { CredentialManager.create(context) }

  val handleSignOut: () -> Unit = {
    signOut(credentialManager = credentialManager, scope = scope, onSignOutComplete = onSignedOut)
  }

  val assignedSession = uiState.session as? TenantSessionState.Assigned
  val defaultSection = assignedSession?.let { SchoolPermissionPolicy.defaultSection(it.role) }

  BackHandler(enabled = assignedSession != null && assignedSession.isActive && uiState.selectedSection != defaultSection) {
    defaultSection?.let { viewModel.selectSection(it) }
  }

  Scaffold(
    topBar = {
      TopAppBar(
        colors =
          TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.primary,
            titleContentColor = MaterialTheme.colorScheme.onPrimary,
            actionIconContentColor = MaterialTheme.colorScheme.onPrimary,
          ),
        title = {
          Column {
            Text(
              text = assignedSession?.school?.name ?: "منصة المدرسة العراقية",
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.Bold,
            )
            val sub =
              when (val s = uiState.session) {
                is TenantSessionState.Assigned -> "${s.membership.schoolId} • ${s.role.arabicLabel}"
                TenantSessionState.Unassigned -> "ربط المدرسة أو تأسيس مدرسة جديدة"
                TenantSessionState.Loading -> "جارٍ التحقق من الجلسة..."
                is TenantSessionState.Error -> "تنبيه الجلسة"
              }
            Text(
              text = sub,
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.86f),
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        },
        actions = {
          IconButton(
            onClick = { viewModel.refreshMembership() },
            modifier = Modifier.testTag("refresh_session_button"),
          ) {
            Icon(Icons.Filled.Refresh, contentDescription = "تحديث الجلسة والعضوية")
          }
          IconButton(
            onClick = handleSignOut,
            modifier = Modifier.testTag("sign_out_button"),
          ) {
            Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = "تسجيل الخروج")
          }
        },
      )
    },
    bottomBar = {
      if (assignedSession != null && assignedSession.isActive) {
        val visibleSections = SchoolPermissionPolicy.visibleSections(assignedSession.role)
        BoxWithConstraints {
          if (maxWidth < 720.dp) {
            CompactSectionBar(
              sections = visibleSections,
              selected = uiState.selectedSection,
              onSelect = viewModel::selectSection,
            )
          }
        }
      }
    },
  ) { innerPadding ->
    Column(modifier = Modifier.fillMaxSize().padding(innerPadding).background(MaterialTheme.colorScheme.background)) {
      if (uiState.isBusy || syncTelemetry.isSyncing) {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
      }

      if (assignedSession != null && assignedSession.isActive) {
        ConnectivityStatusStrip(
          isOnline = uiState.isOnline,
          pendingCount = roomBundle.pendingCount,
          failedCount = roomBundle.failedCount,
          conflictCount = roomBundle.conflicts.size,
          isSyncing = syncTelemetry.isSyncing,
          onSyncNow = { viewModel.triggerManualSync() },
          onOpenConflicts = { viewModel.selectSection(SchoolSection.ANA) },
        )
      }

      uiState.bannerMessage?.let { msg ->
        Surface(color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Text(
              text = msg,
              color = MaterialTheme.colorScheme.onPrimaryContainer,
              style = MaterialTheme.typography.bodySmall,
              modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { viewModel.clearMessages() }) {
              Text("إغلاق")
            }
          }
        }
      }

      uiState.errorMessage?.let { err ->
        Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Text(
              text = err,
              color = MaterialTheme.colorScheme.onErrorContainer,
              style = MaterialTheme.typography.bodySmall,
              modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { viewModel.clearMessages() }) {
              Text("حسناً")
            }
          }
        }
      }

      when (val s = uiState.session) {
        TenantSessionState.Loading -> {
          Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
              CircularProgressIndicator()
              Text("جارٍ تحميل بيانات المدرسة وصلاحيات الدور...", style = MaterialTheme.typography.bodyMedium)
            }
          }
        }
        is TenantSessionState.Error -> {
          Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Card(modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth()) {
              Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("تعذر التحقق من العضوية", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(s.message, style = MaterialTheme.typography.bodySmall)
                Button(onClick = { viewModel.refreshMembership() }, modifier = Modifier.testTag("retry_membership_button")) {
                  Text("إعادة المحاولة")
                }
              }
            }
          }
        }
        TenantSessionState.Unassigned -> {
          OnboardingTenantScreen(uiState = uiState, viewModel = viewModel)
        }
        is TenantSessionState.Assigned -> {
          if (!s.isActive) {
            RevokedAccountCard(schoolId = s.membership.schoolId, onRefresh = { viewModel.refreshMembership() })
          } else {
            val visibleSections = SchoolPermissionPolicy.visibleSections(s.role)
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
              val isExpanded = maxWidth >= 720.dp
              Row(modifier = Modifier.fillMaxSize()) {
                if (isExpanded) {
                  NavigationRail(modifier = Modifier.fillMaxHeight().verticalScroll(rememberScrollState())) {
                    visibleSections.forEach { sec ->
                      NavigationRailItem(
                        selected = uiState.selectedSection == sec,
                        onClick = { viewModel.selectSection(sec) },
                        icon = { Icon(sec.icon, contentDescription = sec.arabicTitle) },
                        label = { Text(sec.shortLabel, maxLines = 1) },
                        modifier = Modifier.testTag("nav_rail_${sec.code.lowercase()}"),
                      )
                    }
                  }
                }
                Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                  SectionRouter(
                    section = uiState.selectedSection,
                    session = s,
                    uiState = uiState,
                    roomBundle = roomBundle,
                    viewModel = viewModel,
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

@Composable
private fun CompactSectionBar(
  sections: List<SchoolSection>,
  selected: SchoolSection,
  onSelect: (SchoolSection) -> Unit,
) {
  Surface(
    tonalElevation = 3.dp,
    shadowElevation = 6.dp,
    color = MaterialTheme.colorScheme.surface,
    modifier = Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 8.dp),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      sections.forEach { section ->
        val isSelected = section == selected
        FilterChip(
          selected = isSelected,
          onClick = { onSelect(section) },
          label = { Text(section.shortLabel, fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal) },
          leadingIcon = { Icon(section.icon, contentDescription = section.arabicTitle, modifier = Modifier.size(18.dp)) },
          colors =
            FilterChipDefaults.filterChipColors(
              selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
              selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
              selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ),
          modifier = Modifier.testTag("nav_tab_${section.code.lowercase()}"),
        )
      }
    }
  }
}

@Composable
private fun RevokedAccountCard(schoolId: String, onRefresh: () -> Unit) {
  Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
    Card(
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
      modifier = Modifier.widthIn(max = 500.dp).fillMaxWidth(),
    ) {
      Column(modifier = Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(Icons.Filled.Block, contentDescription = "حساب موقوف", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(40.dp))
        Text("تم تعليق وصولك إلى المدرسة ($schoolId)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text("تفرض قواعد أمان الخادم إيقاف القراءة والكتابة لأي عضوية غير فعالة. راجع مدير المدرسة لإعادة التفعيل.", style = MaterialTheme.typography.bodySmall)
        OutlinedButton(onClick = onRefresh) {
          Text("إعادة التحقق")
        }
      }
    }
  }
}

@Composable
private fun OnboardingTenantScreen(uiState: SchoolAppUiState, viewModel: SchoolViewModel) {
  var tab by rememberSaveable { mutableIntStateOf(0) }
  var schoolId by rememberSaveable { mutableStateOf("school_baghdad_demo") }
  var schoolName by rememberSaveable { mutableStateOf("ثانوية الرصافة النموذجية") }
  var governorate by rememberSaveable { mutableStateOf("بغداد") }
  var academicYear by rememberSaveable { mutableStateOf("2025-2026") }
  var joinSchoolId by rememberSaveable { mutableStateOf("") }
  var inviteCode by rememberSaveable { mutableStateOf("") }

  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(16.dp),
  ) {
    Card(modifier = Modifier.widthIn(max = 600.dp).fillMaxWidth()) {
      Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
          Icon(Icons.Filled.School, contentDescription = "تهيئة المدرسة", tint = MaterialTheme.colorScheme.primary)
          Text("تأسيس مدرسة جديدة أو قبول دعوة", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
        TabRow(selectedTabIndex = tab) {
          Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("تأسيس مدرسة (مدير)") }, icon = { Icon(Icons.Filled.AddBusiness, contentDescription = null) })
          Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("قبول دعوة زميل") }, icon = { Icon(Icons.Filled.MailOutline, contentDescription = null) })
        }

        if (tab == 0) {
          OutlinedTextField(value = schoolId, onValueChange = { schoolId = it }, label = { Text("معرّف المدرسة الفريد (School ID)") }, modifier = Modifier.fillMaxWidth().testTag("create_school_id_input"), singleLine = true)
          OutlinedTextField(value = schoolName, onValueChange = { schoolName = it }, label = { Text("اسم المدرسة") }, modifier = Modifier.fillMaxWidth().testTag("create_school_name_input"), singleLine = true)
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = governorate, onValueChange = { governorate = it }, label = { Text("المحافظة") }, modifier = Modifier.weight(1f), singleLine = true)
            OutlinedTextField(value = academicYear, onValueChange = { academicYear = it }, label = { Text("السنة الدراسية") }, modifier = Modifier.weight(1f), singleLine = true)
          }
          Button(
            onClick = { viewModel.createSchool(schoolId, schoolName, governorate, academicYear) },
            enabled = !uiState.isBusy,
            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("create_school_submit_button"),
          ) {
            Text("إنشاء المدرسة وتعييني كمدير ذرياً")
          }
        } else {
          OutlinedTextField(value = joinSchoolId, onValueChange = { joinSchoolId = it }, label = { Text("معرّف المدرسة (School ID)") }, modifier = Modifier.fillMaxWidth().testTag("join_school_id_input"), singleLine = true)
          OutlinedTextField(value = inviteCode, onValueChange = { inviteCode = it }, label = { Text("رمز الدعوة (INV_...)") }, modifier = Modifier.fillMaxWidth().testTag("join_invite_code_input"), singleLine = true)
          Button(
            onClick = { viewModel.acceptInvite(joinSchoolId, inviteCode) },
            enabled = !uiState.isBusy,
            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("accept_invite_submit_button"),
          ) {
            Text("قبول الدعوة وتفعيل العضوية")
          }
        }
      }
    }
  }
}

@Composable
private fun SectionRouter(
  section: SchoolSection,
  session: TenantSessionState.Assigned,
  uiState: SchoolAppUiState,
  roomBundle: SchoolRoomBundle,
  viewModel: SchoolViewModel,
) {
  when (section) {
    SchoolSection.ADM -> AdminModuleScreen(session, uiState, roomBundle, viewModel)
    SchoolSection.TCH -> TeachersModuleScreen(session, roomBundle)
    SchoolSection.STD -> StudentsModuleScreen(session, roomBundle, viewModel)
    SchoolSection.ATT -> AttendanceModuleScreen(session, roomBundle, viewModel)
    SchoolSection.GRD -> GradesModuleScreen(session, uiState, roomBundle, viewModel)
    SchoolSection.CAL -> CalendarModuleScreen(session, roomBundle, viewModel)
    SchoolSection.FIN -> FinanceModuleScreen(session, roomBundle, viewModel)
    SchoolSection.EDU -> EduModuleScreen(session, uiState, roomBundle, viewModel)
    SchoolSection.DSO -> DigitalOfficeModuleScreen(session, roomBundle, viewModel)
    SchoolSection.ANA -> AnalyticsAndSyncModuleScreen(session, roomBundle, viewModel)
  }
}
