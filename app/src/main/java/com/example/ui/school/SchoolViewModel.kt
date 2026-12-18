package com.example.ui.school

import android.content.Context
import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.network.NetworkMonitor
import com.example.core.pdf.DigitalOfficePdfGenerator
import com.example.core.rbac.SchoolPermissionPolicy
import com.example.core.rbac.SchoolSection
import com.example.data.local.LocalAttendanceEntity
import com.example.data.local.LocalAuditLogEntity
import com.example.data.local.LocalCalendarEventEntity
import com.example.data.local.LocalClassEntity
import com.example.data.local.LocalDigitalOfficeDocEntity
import com.example.data.local.LocalEduMaterialEntity
import com.example.data.local.LocalFinanceEntity
import com.example.data.local.LocalGradeEntity
import com.example.data.local.LocalMemberEntity
import com.example.data.local.LocalStudentBillingEntity
import com.example.data.local.LocalStudentEntity
import com.example.data.local.SyncConflictEntity
import com.example.data.local.SyncOutboxEntity
import com.example.data.model.GlobalMembership
import com.example.data.model.SchoolMember
import com.example.data.model.SchoolRole
import com.example.data.model.SchoolTenant
import com.example.data.repository.IsolationProbeOutcome
import com.example.data.repository.MembershipLookupResult
import com.example.data.repository.Phase1TenantRepository
import com.example.data.repository.SchoolRepository
import com.example.data.sync.SyncEngine
import com.example.data.sync.SyncTelemetry
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface TenantSessionState {
  data object Loading : TenantSessionState

  data object Unassigned : TenantSessionState

  data class Assigned(
    val membership: GlobalMembership,
    val school: SchoolTenant?,
    val member: SchoolMember?,
  ) : TenantSessionState {
    val role: SchoolRole
      get() = membership.parsedRole()

    val isActive: Boolean
      get() = membership.active && (member?.active ?: true)
  }

  data class Error(val message: String) : TenantSessionState
}

data class SchoolAppUiState(
  val session: TenantSessionState = TenantSessionState.Loading,
  val selectedSection: SchoolSection = SchoolSection.ADM,
  val isOnline: Boolean = false,
  val isBusy: Boolean = false,
  val bannerMessage: String? = null,
  val errorMessage: String? = null,
  val lastInviteCode: String? = null,
  val isolationResultMessage: String? = null,
  val isolationVerified: Boolean? = null,
  val catalogClasses: List<String> = emptyList(),
  val catalogSubjects: List<String> = emptyList(),
)

data class SchoolRoomBundle(
  val students: List<LocalStudentEntity> = emptyList(),
  val billingProfiles: List<LocalStudentBillingEntity> = emptyList(),
  val classes: List<LocalClassEntity> = emptyList(),
  val members: List<LocalMemberEntity> = emptyList(),
  val attendance: List<LocalAttendanceEntity> = emptyList(),
  val grades: List<LocalGradeEntity> = emptyList(),
  val calendarEvents: List<LocalCalendarEventEntity> = emptyList(),
  val financeRecords: List<LocalFinanceEntity> = emptyList(),
  val eduMaterials: List<LocalEduMaterialEntity> = emptyList(),
  val dsoDocs: List<LocalDigitalOfficeDocEntity> = emptyList(),
  val auditLogs: List<LocalAuditLogEntity> = emptyList(),
  val outbox: List<SyncOutboxEntity> = emptyList(),
  val pendingCount: Int = 0,
  val failedCount: Int = 0,
  val conflicts: List<SyncConflictEntity> = emptyList(),
)

@OptIn(ExperimentalCoroutinesApi::class)
class SchoolViewModel(
  private val uid: String,
  private val tenantRepo: Phase1TenantRepository,
  private val schoolRepo: SchoolRepository,
  private val syncEngine: SyncEngine,
  private val networkMonitor: NetworkMonitor,
) : ViewModel() {

  private val _uiState = MutableStateFlow(SchoolAppUiState(isOnline = networkMonitor.isCurrentlyOnline()))
  val uiState: StateFlow<SchoolAppUiState> = _uiState.asStateFlow()

  val syncTelemetry: StateFlow<SyncTelemetry> = syncEngine.telemetry

  private val activeSchoolIdFlow = MutableStateFlow<String?>(null)

  private val coreDataFlow: Flow<List<Any>> =
    activeSchoolIdFlow
      .flatMapLatest { schoolId ->
        if (schoolId == null) {
          flowOf(emptyList())
        } else {
          combine(
            schoolRepo.observeStudents(schoolId),
            schoolRepo.observeBillingProfiles(schoolId),
            schoolRepo.observeClasses(schoolId),
            schoolRepo.observeMembers(schoolId),
            schoolRepo.observeAttendance(schoolId),
          ) { students, billing, classes, members, attendance ->
            listOf(students, billing, classes, members, attendance)
          }
        }
      }

  private val opsDataFlow: Flow<List<Any>> =
    activeSchoolIdFlow
      .flatMapLatest { schoolId ->
        if (schoolId == null) {
          flowOf(emptyList())
        } else {
          combine(
            schoolRepo.observeGrades(schoolId),
            schoolRepo.observeCalendar(schoolId),
            schoolRepo.observeFinance(schoolId),
            schoolRepo.observeEdu(schoolId),
            schoolRepo.observeDigitalOffice(schoolId),
          ) { grades, cal, fin, edu, dso ->
            listOf(grades, cal, fin, edu, dso)
          }
        }
      }

  private val syncDataFlow: Flow<List<Any>> =
    activeSchoolIdFlow
      .flatMapLatest { schoolId ->
        if (schoolId == null) {
          flowOf(emptyList())
        } else {
          combine(
            schoolRepo.observeAuditLogs(schoolId),
            schoolRepo.observeOutbox(schoolId),
            schoolRepo.observePendingCount(schoolId),
            schoolRepo.observeFailedCount(schoolId),
            schoolRepo.observeConflicts(schoolId),
          ) { audits, outbox, pending, failed, conflicts ->
            listOf(audits, outbox, pending, failed, conflicts)
          }
        }
      }

  @Suppress("UNCHECKED_CAST")
  val roomBundle: StateFlow<SchoolRoomBundle> =
    combine(coreDataFlow, opsDataFlow, syncDataFlow) { core, ops, sync ->
        if (core.isEmpty() || ops.isEmpty() || sync.isEmpty()) {
          SchoolRoomBundle()
        } else {
          SchoolRoomBundle(
            students = core[0] as List<LocalStudentEntity>,
            billingProfiles = core[1] as List<LocalStudentBillingEntity>,
            classes = core[2] as List<LocalClassEntity>,
            members = core[3] as List<LocalMemberEntity>,
            attendance = core[4] as List<LocalAttendanceEntity>,
            grades = ops[0] as List<LocalGradeEntity>,
            calendarEvents = ops[1] as List<LocalCalendarEventEntity>,
            financeRecords = ops[2] as List<LocalFinanceEntity>,
            eduMaterials = ops[3] as List<LocalEduMaterialEntity>,
            dsoDocs = ops[4] as List<LocalDigitalOfficeDocEntity>,
            auditLogs = sync[0] as List<LocalAuditLogEntity>,
            outbox = sync[1] as List<SyncOutboxEntity>,
            pendingCount = sync[2] as Int,
            failedCount = sync[3] as Int,
            conflicts = sync[4] as List<SyncConflictEntity>,
          )
        }
      }
      .stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = SchoolRoomBundle(),
      )

  init {
    observeNetworkAndAutoSync()
    refreshMembership()
  }

  private fun observeNetworkAndAutoSync() {
    viewModelScope.launch {
      networkMonitor.isOnlineFlow.collect { online ->
        val wasOffline = !_uiState.value.isOnline
        _uiState.update { it.copy(isOnline = online) }
        val schoolId = activeSchoolIdFlow.value
        if (online && wasOffline && schoolId != null) {
          syncEngine.syncNow(schoolId, true)
        }
      }
    }
  }

  fun refreshMembership() {
    viewModelScope.launch {
      _uiState.update { it.copy(session = TenantSessionState.Loading, errorMessage = null) }
      tenantRepo
        .loadCurrentMembership()
        .onSuccess { res ->
          when (res) {
            is MembershipLookupResult.Unassigned -> {
              syncEngine.stopRealtimePull()
              syncEngine.purgeAllLocalData()
              activeSchoolIdFlow.value = null
              _uiState.update { it.copy(session = TenantSessionState.Unassigned) }
            }
            is MembershipLookupResult.Assigned -> {
              val schoolId = res.membership.schoolId
              val role = res.membership.parsedRole()
              val isActive = res.membership.active && (res.member?.active ?: true)
              val assignedClasses = res.member?.assignedClassIds ?: emptyList()
              val assignedSubjects = res.member?.assignedSubjects ?: emptyList()

              syncEngine.purgeOtherSchools(schoolId)
              activeSchoolIdFlow.value = schoolId
              val defaultSec = SchoolPermissionPolicy.defaultSection(role)
              val currentSec = _uiState.value.selectedSection
              val allowed = SchoolPermissionPolicy.visibleSections(role)
              _uiState.update {
                it.copy(
                  session = TenantSessionState.Assigned(res.membership, res.school, res.member),
                  selectedSection = if (currentSec in allowed) currentSec else defaultSec,
                )
              }

              if (isActive) {
                syncEngine.startRealtimePull(
                  scope = viewModelScope,
                  schoolId = schoolId,
                  role = role,
                  uid = uid,
                  assignedClassIds = assignedClasses,
                  assignedSubjects = assignedSubjects,
                )
                refreshCatalog(schoolId)
                syncEngine.syncNow(schoolId, _uiState.value.isOnline)
              } else {
                syncEngine.stopRealtimePull()
              }
            }
          }
        }
        .onFailure { err ->
          syncEngine.stopRealtimePull()
          _uiState.update {
            it.copy(session = TenantSessionState.Error(err.localizedMessage ?: "تعذر تحميل عضوية المدرسة"))
          }
        }
    }
  }

  private fun refreshCatalog(schoolId: String) {
    viewModelScope.launch {
      schoolRepo.readAcademicCatalog(schoolId).onSuccess { (classes, subjects) ->
        _uiState.update { it.copy(catalogClasses = classes, catalogSubjects = subjects) }
      }
    }
  }

  fun selectSection(section: SchoolSection) {
    _uiState.update { it.copy(selectedSection = section, bannerMessage = null, errorMessage = null) }
  }

  fun clearMessages() {
    _uiState.update { it.copy(bannerMessage = null, errorMessage = null) }
  }

  fun triggerManualSync() {
    val schoolId = activeSchoolIdFlow.value ?: return
    viewModelScope.launch {
      if (!_uiState.value.isOnline) {
        _uiState.update { it.copy(errorMessage = "لا يوجد اتصال بالإنترنت حالياً؛ العمليات محفوظة في طابور المزامنة.") }
        return@launch
      }
      syncEngine.syncNow(schoolId, true)
      refreshCatalog(schoolId)
    }
  }

  // --- Onboarding ---
  fun createSchool(schoolId: String, name: String, governorate: String, year: String) {
    viewModelScope.launch {
      _uiState.update { it.copy(isBusy = true, bannerMessage = null, errorMessage = null) }
      tenantRepo
        .createSchoolAtomic(schoolId, name, governorate, year)
        .onSuccess {
          _uiState.update {
            it.copy(isBusy = false, bannerMessage = "تم تأسيس المدرسة ($schoolId) وتفعيل الحساب بنجاح.")
          }
          refreshMembership()
        }
        .onFailure { e ->
          _uiState.update { it.copy(isBusy = false, errorMessage = e.localizedMessage ?: "فشل إنشاء المدرسة") }
        }
    }
  }

  fun acceptInvite(schoolId: String, inviteCode: String) {
    viewModelScope.launch {
      _uiState.update { it.copy(isBusy = true, bannerMessage = null, errorMessage = null) }
      tenantRepo
        .acceptInvite(schoolId, inviteCode)
        .onSuccess {
          _uiState.update {
            it.copy(isBusy = false, bannerMessage = "تم قبول الدعوة والانضمام إلى ($schoolId).")
          }
          refreshMembership()
        }
        .onFailure { e ->
          _uiState.update { it.copy(isBusy = false, errorMessage = e.localizedMessage ?: "فشل قبول الدعوة") }
        }
    }
  }

  // --- Governance (ADM) ---
  fun createInvite(targetEmail: String, role: SchoolRole) {
    val session = _uiState.value.session as? TenantSessionState.Assigned ?: return
    viewModelScope.launch {
      _uiState.update { it.copy(isBusy = true, bannerMessage = null, errorMessage = null) }
      tenantRepo
        .createInvite(session.membership.schoolId, targetEmail, role)
        .onSuccess { code ->
          _uiState.update {
            it.copy(
              isBusy = false,
              lastInviteCode = code,
              bannerMessage = "تم إنشاء دعوة ($code) لدور ${role.arabicLabel}",
            )
          }
        }
        .onFailure { e ->
          _uiState.update { it.copy(isBusy = false, errorMessage = e.localizedMessage ?: "فشل إنشاء الدعوة") }
        }
    }
  }

  fun addClass(classId: String, gradeName: String, sectionName: String) {
    val session = _uiState.value.session as? TenantSessionState.Assigned ?: return
    runMutation("تم حفظ الصف في القاعدة المحلية وسيتم رفعه مع الفهرس.") {
      schoolRepo.addClass(
        schoolId = session.membership.schoolId,
        actorRole = session.role,
        classId = classId,
        gradeName = gradeName,
        sectionName = sectionName,
        isOnline = _uiState.value.isOnline,
      )
    }
  }

  fun addSubject(subjectName: String) {
    val session = _uiState.value.session as? TenantSessionState.Assigned ?: return
    viewModelScope.launch {
      _uiState.update { it.copy(isBusy = true, bannerMessage = null, errorMessage = null) }
      schoolRepo
        .addSubjectToCatalog(session.membership.schoolId, subjectName)
        .onSuccess {
          refreshCatalog(session.membership.schoolId)
          _uiState.update { it.copy(isBusy = false, bannerMessage = "تمت إضافة المادة ($subjectName) إلى الفهرس.") }
        }
        .onFailure { e ->
          _uiState.update { it.copy(isBusy = false, errorMessage = e.localizedMessage ?: "فشل إضافة المادة") }
        }
    }
  }

  fun updateMember(
    member: LocalMemberEntity,
    newRole: SchoolRole,
    isActive: Boolean,
    assignedClassIds: List<String>,
    assignedSubjects: List<String>,
  ) {
    val session = _uiState.value.session as? TenantSessionState.Assigned ?: return
    viewModelScope.launch {
      _uiState.update { it.copy(isBusy = true, bannerMessage = null, errorMessage = null) }
      schoolRepo
        .updateMemberStatusAndAssignments(
          schoolId = session.membership.schoolId,
          member = member,
          newRole = newRole,
          isActive = isActive,
          assignedClassIds = assignedClassIds,
          assignedSubjects = assignedSubjects,
        )
        .onSuccess {
          _uiState.update { it.copy(isBusy = false, bannerMessage = "تم تحديث صلاحيات العضو وتكليفاته.") }
        }
        .onFailure { e ->
          _uiState.update { it.copy(isBusy = false, errorMessage = e.localizedMessage ?: "تعذر تحديث العضو") }
        }
    }
  }

  fun grantDelegation(techUid: String, scopes: List<String>, hours: Int) {
    val session = _uiState.value.session as? TenantSessionState.Assigned ?: return
    viewModelScope.launch {
      _uiState.update { it.copy(isBusy = true, bannerMessage = null, errorMessage = null) }
      schoolRepo
        .grantTechDelegation(session.membership.schoolId, techUid, scopes, hours)
        .onSuccess {
          _uiState.update {
            it.copy(isBusy = false, bannerMessage = "تم منح تفويض تقني مؤقت لمدة $hours ساعة.")
          }
        }
        .onFailure { e ->
          _uiState.update { it.copy(isBusy = false, errorMessage = e.localizedMessage ?: "فشل منح التفويض") }
        }
    }
  }

  fun probeIsolation(otherSchoolId: String) {
    viewModelScope.launch {
      _uiState.update {
        it.copy(isBusy = true, isolationResultMessage = null, isolationVerified = null, errorMessage = null)
      }
      tenantRepo
        .probeCrossSchoolAccess(otherSchoolId)
        .onSuccess { outcome ->
          when (outcome) {
            is IsolationProbeOutcome.DeniedByRules ->
              _uiState.update {
                it.copy(
                  isBusy = false,
                  isolationVerified = true,
                  isolationResultMessage = "العزل الأمني يعمل: رفض الخادم الوصول إلى ($otherSchoolId) (${outcome.detail}).",
                )
              }
            is IsolationProbeOutcome.UnexpectedlyAllowed ->
              _uiState.update {
                it.copy(
                  isBusy = false,
                  isolationVerified = false,
                  isolationResultMessage = "تحذير: سمح الخادم بقراءة ${outcome.count} سجلات من ($otherSchoolId)!",
                )
              }
          }
        }
        .onFailure { e ->
          _uiState.update {
            it.copy(
              isBusy = false,
              isolationVerified = false,
              isolationResultMessage = "تعذر إتمام الفحص: ${e.localizedMessage}",
            )
          }
        }
    }
  }

  // --- Module Mutations (Queued Offline-First via Room + SyncEngine) ---
  fun saveStudent(existing: LocalStudentEntity?, fullName: String, classId: String, status: String) {
    val session = _uiState.value.session as? TenantSessionState.Assigned ?: return
    runMutation("تم حفظ بيانات الطالب محلياً وجدولة المزامنة.") {
      schoolRepo.saveStudent(session.membership.schoolId, session.role, existing, fullName, classId, status, _uiState.value.isOnline)
    }
  }

  fun saveBillingProfile(
    existing: LocalStudentBillingEntity?,
    studentId: String,
    displayName: String,
    gradeLabel: String,
    feeStatus: String,
    balanceIqd: Double,
  ) {
    val session = _uiState.value.session as? TenantSessionState.Assigned ?: return
    runMutation("تم تحديث الملف المالي للطالب في Room وجدولة المزامنة.") {
      schoolRepo.saveBillingProfile(
        session.membership.schoolId,
        session.role,
        existing,
        studentId,
        displayName,
        gradeLabel,
        feeStatus,
        balanceIqd,
        _uiState.value.isOnline,
      )
    }
  }

  fun recordAttendance(
    existing: LocalAttendanceEntity?,
    studentId: String,
    studentName: String,
    classId: String,
    dateIso: String,
    state: String,
  ) {
    val session = _uiState.value.session as? TenantSessionState.Assigned ?: return
    runMutation("تم تسجيل حضور الطالب $studentName ($state).") {
      schoolRepo.recordAttendance(
        session.membership.schoolId,
        session.role,
        existing,
        studentId,
        studentName,
        classId,
        dateIso,
        state,
        _uiState.value.isOnline,
      )
    }
  }

  fun saveGrade(
    existing: LocalGradeEntity?,
    studentId: String,
    studentName: String,
    classId: String,
    subject: String,
    score: Double,
    approve: Boolean,
    reviewNote: String,
  ) {
    val session = _uiState.value.session as? TenantSessionState.Assigned ?: return
    runMutation("تم حفظ الدرجة في القاعدة المحلية وجدولة المزامنة.") {
      schoolRepo.saveGrade(
        session.membership.schoolId,
        session.role,
        existing,
        studentId,
        studentName,
        classId,
        subject,
        score,
        approve,
        reviewNote,
        _uiState.value.isOnline,
      )
    }
  }

  fun saveCalendarEvent(
    existing: LocalCalendarEventEntity?,
    title: String,
    eventType: String,
    dateIso: String,
    timeSlot: String,
    classId: String,
  ) {
    val session = _uiState.value.session as? TenantSessionState.Assigned ?: return
    runMutation("تم حفظ الحدث في التقويم وجدولة المزامنة.") {
      schoolRepo.saveCalendarEvent(
        session.membership.schoolId,
        session.role,
        existing,
        title,
        eventType,
        dateIso,
        timeSlot,
        classId,
        _uiState.value.isOnline,
      )
    }
  }

  fun saveFinanceRecord(
    existing: LocalFinanceEntity?,
    type: String,
    amountIqd: Double,
    category: String,
    description: String,
    approve: Boolean,
  ) {
    val session = _uiState.value.session as? TenantSessionState.Assigned ?: return
    runMutation("تم تسجيل القيد المالي محلياً وجدولة المزامنة.") {
      schoolRepo.saveFinanceRecord(
        session.membership.schoolId,
        session.role,
        existing,
        type,
        amountIqd,
        category,
        description,
        approve,
        _uiState.value.isOnline,
      )
    }
  }

  fun saveEduMaterial(
    existing: LocalEduMaterialEntity?,
    classId: String,
    subject: String,
    materialType: String,
    title: String,
    body: String,
    isSchoolWide: Boolean,
    status: String,
  ) {
    val session = _uiState.value.session as? TenantSessionState.Assigned ?: return
    runMutation("تم حفظ المحتوى التعليمي محلياً وجدولة المزامنة.") {
      schoolRepo.saveEduMaterial(
        session.membership.schoolId,
        session.role,
        existing,
        classId,
        subject,
        materialType,
        title,
        body,
        isSchoolWide,
        status,
        _uiState.value.isOnline,
      )
    }
  }

  fun saveDigitalOfficeDoc(
    existing: LocalDigitalOfficeDocEntity?,
    docType: String,
    category: String,
    refNumber: String,
    title: String,
    body: String,
    counterparty: String,
    trackingStatus: String,
    isCircular: Boolean,
  ) {
    val session = _uiState.value.session as? TenantSessionState.Assigned ?: return
    runMutation("تم حفظ المعاملة في المكتب الرقمي وجدولة المزامنة.") {
      schoolRepo.saveDigitalOfficeDoc(
        session.membership.schoolId,
        session.role,
        existing,
        docType,
        category,
        refNumber,
        title,
        body,
        counterparty,
        trackingStatus,
        isCircular,
        _uiState.value.isOnline,
      )
    }
  }

  fun exportDsoPdfAndCreateShareIntent(context: Context, doc: LocalDigitalOfficeDocEntity): Intent? {
    val session = _uiState.value.session as? TenantSessionState.Assigned ?: return null
    return try {
      val schoolName = session.school?.name ?: session.membership.schoolId
      val result = DigitalOfficePdfGenerator.generatePdf(context, schoolName, doc)
      _uiState.update { it.copy(bannerMessage = "تم توليد ملف PDF: ${result.file.name}") }
      Intent.createChooser(
        DigitalOfficePdfGenerator.buildShareIntent(result.uri, doc.title),
        "مشاركة أو طباعة الوثيقة الرسمية",
      )
    } catch (e: Exception) {
      _uiState.update { it.copy(errorMessage = "فشل توليد PDF: ${e.localizedMessage}") }
      null
    }
  }

  // --- Conflict & Outbox Actions ---
  fun resolveConflict(conflictId: String, keepLocal: Boolean) {
    viewModelScope.launch {
      _uiState.update { it.copy(isBusy = true, bannerMessage = null, errorMessage = null) }
      syncEngine
        .resolveConflict(conflictId, keepLocal, _uiState.value.isOnline)
        .onSuccess {
          val msg =
            if (keepLocal) "تم اعتماد نسختك المحلية وإعادة جدولتها للمزامنة."
            else "تم اعتماد نسخة الخادم وتحديث القاعدة المحلية."
          _uiState.update { it.copy(isBusy = false, bannerMessage = msg) }
        }
        .onFailure { e ->
          _uiState.update { it.copy(isBusy = false, errorMessage = e.localizedMessage ?: "تعذر حل التعارض") }
        }
    }
  }

  fun retryOutbox(outboxId: String) {
    viewModelScope.launch { syncEngine.retryFailedItem(outboxId, _uiState.value.isOnline) }
  }

  fun discardOutbox(outboxId: String) {
    viewModelScope.launch {
      syncEngine.discardOutboxItem(outboxId)
      _uiState.update { it.copy(bannerMessage = "تمت إزالة العملية المعلقة من طابور المزامنة.") }
    }
  }

  private fun runMutation(successMessage: String, block: suspend () -> Result<Unit>) {
    viewModelScope.launch {
      _uiState.update { it.copy(isBusy = true, bannerMessage = null, errorMessage = null) }
      block()
        .onSuccess {
          val suffix = if (_uiState.value.isOnline) " (مزامنة فورية)" else " (وضع عدم الاتصال)"
          _uiState.update { it.copy(isBusy = false, bannerMessage = successMessage + suffix) }
        }
        .onFailure { e ->
          _uiState.update { it.copy(isBusy = false, errorMessage = e.localizedMessage ?: "فشل حفظ البيانات") }
        }
    }
  }

  override fun onCleared() {
    super.onCleared()
    syncEngine.stopRealtimePull()
  }
}
