package com.example.data.repository

import com.example.core.firebase.OperationType
import com.example.core.firebase.handleFirestoreError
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
import com.example.data.local.SchoolLocalDatabase
import com.example.data.local.SyncConflictEntity
import com.example.data.local.SyncOutboxEntity
import com.example.data.local.SyncState
import com.example.data.model.SchoolRole
import com.example.data.sync.SyncEngine
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import java.util.Date
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.tasks.await
import org.json.JSONObject

class SchoolRepository(
  private val localDb: SchoolLocalDatabase,
  private val firestore: FirebaseFirestore,
  private val auth: FirebaseAuth,
  private val syncEngine: SyncEngine,
) {
  private val dao = localDb.schoolDataDao()
  private val queueDao = localDb.syncQueueDao()

  private fun uid(): String =
    auth.currentUser?.uid ?: throw IllegalStateException("المستخدم غير مسجل الدخول")

  private fun actorName(): String =
    auth.currentUser?.displayName?.takeIf { it.isNotBlank() }
      ?: auth.currentUser?.email
      ?: uid()

  // --- Reactive Room Flows (Strict schoolId Isolation) ---
  fun observeStudents(schoolId: String): Flow<List<LocalStudentEntity>> = dao.observeStudents(schoolId)

  fun observeBillingProfiles(schoolId: String): Flow<List<LocalStudentBillingEntity>> =
    dao.observeBillingProfiles(schoolId)

  fun observeClasses(schoolId: String): Flow<List<LocalClassEntity>> = dao.observeClasses(schoolId)

  fun observeMembers(schoolId: String): Flow<List<LocalMemberEntity>> = dao.observeMembers(schoolId)

  fun observeAttendance(schoolId: String): Flow<List<LocalAttendanceEntity>> =
    dao.observeAttendance(schoolId)

  fun observeGrades(schoolId: String): Flow<List<LocalGradeEntity>> = dao.observeGrades(schoolId)

  fun observeCalendar(schoolId: String): Flow<List<LocalCalendarEventEntity>> =
    dao.observeCalendarEvents(schoolId)

  fun observeFinance(schoolId: String): Flow<List<LocalFinanceEntity>> =
    dao.observeFinanceRecords(schoolId)

  fun observeEdu(schoolId: String): Flow<List<LocalEduMaterialEntity>> = dao.observeEduMaterials(schoolId)

  fun observeDigitalOffice(schoolId: String): Flow<List<LocalDigitalOfficeDocEntity>> =
    dao.observeDigitalOfficeDocs(schoolId)

  fun observeAuditLogs(schoolId: String): Flow<List<LocalAuditLogEntity>> =
    dao.observeAuditLogs(schoolId)

  fun observeOutbox(schoolId: String): Flow<List<SyncOutboxEntity>> =
    queueDao.observeActiveOutbox(schoolId)

  fun observePendingCount(schoolId: String): Flow<Int> = queueDao.observePendingCount(schoolId)

  fun observeFailedCount(schoolId: String): Flow<Int> = queueDao.observeFailedCount(schoolId)

  fun observeConflicts(schoolId: String): Flow<List<SyncConflictEntity>> =
    queueDao.observeOpenConflicts(schoolId)

  // --- Offline-First Queue Mutations ---
  suspend fun addClass(
    schoolId: String,
    actorRole: SchoolRole,
    classId: String,
    gradeName: String,
    sectionName: String,
    isOnline: Boolean,
  ): Result<Unit> = runCatching {
    val cleanId = classId.trim()
    require(cleanId.length in 3..64 && cleanId.matches(Regex("^[a-zA-Z0-9_\\-]+$"))) {
      "معرف الصف يجب أن يكون 3-64 حرفاً بالإنكليزية أو أرقاماً أو _"
    }
    val payload =
      JSONObject()
        .put("gradeName", gradeName.trim())
        .put("sectionName", sectionName.trim())
        .toString()
    val now = System.currentTimeMillis()
    syncEngine.enqueueMutation(
      schoolId = schoolId,
      actorUid = uid(),
      actorName = actorName(),
      actorRole = actorRole,
      collection = "classes",
      entityId = cleanId,
      operation = "CREATE",
      expectedVersion = 0L,
      payloadJson = payload,
      auditSummary = "إضافة صف دراسي: $gradeName - $sectionName",
    ) {
      dao.upsertClass(
        LocalClassEntity(
          id = cleanId,
          schoolId = schoolId,
          classId = cleanId,
          gradeName = gradeName.trim(),
          sectionName = sectionName.trim(),
          version = 1L,
          syncState = SyncState.PENDING_CREATE,
          updatedAtMillis = now,
        )
      )
    }
    syncEngine.syncNow(schoolId, isOnline)
  }

  suspend fun saveStudent(
    schoolId: String,
    actorRole: SchoolRole,
    existing: LocalStudentEntity?,
    fullName: String,
    classId: String,
    status: String,
    isOnline: Boolean,
  ): Result<Unit> = runCatching {
    val cleanName = fullName.trim()
    val cleanClass = classId.trim()
    require(cleanName.length in 2..100) { "اسم الطالب يجب أن يكون بين 2 و 100 حرف" }
    require(cleanClass.length in 3..128) { "اختر صفاً دراسياً صالحاً" }
    val id = existing?.id ?: "stu_${UUID.randomUUID().toString().replace("-", "").take(10)}"
    val op = if (existing == null) "CREATE" else if (status == "ARCHIVED" && existing.status != "ARCHIVED") "ARCHIVE" else "UPDATE"
    val expectedVer = existing?.version ?: 0L
    val payload =
      JSONObject()
        .put("fullName", cleanName)
        .put("classId", cleanClass)
        .put("status", status)
        .toString()
    val now = System.currentTimeMillis()
    syncEngine.enqueueMutation(
      schoolId = schoolId,
      actorUid = uid(),
      actorName = actorName(),
      actorRole = actorRole,
      collection = "students",
      entityId = id,
      operation = op,
      expectedVersion = expectedVer,
      payloadJson = payload,
      auditSummary = if (existing == null) "تسجيل طالب جديد: $cleanName" else "تحديث بيانات الطالب: $cleanName",
    ) {
      dao.upsertStudent(
        LocalStudentEntity(
          id = id,
          schoolId = schoolId,
          classId = cleanClass,
          fullName = cleanName,
          status = status,
          version = existing?.version ?: 1L,
          updatedByUid = uid(),
          syncState = if (existing == null) SyncState.PENDING_CREATE else SyncState.PENDING_UPDATE,
          updatedAtMillis = now,
        )
      )
    }
    syncEngine.syncNow(schoolId, isOnline)
  }

  suspend fun saveBillingProfile(
    schoolId: String,
    actorRole: SchoolRole,
    existing: LocalStudentBillingEntity?,
    studentId: String,
    displayName: String,
    gradeLabel: String,
    feeStatus: String,
    balanceIqd: Double,
    isOnline: Boolean,
  ): Result<Unit> = runCatching {
    val cleanId = existing?.id ?: studentId.trim().ifBlank { "bp_${UUID.randomUUID().toString().replace("-", "").take(10)}" }
    require(displayName.trim().length in 2..100) { "الاسم يجب أن يكون 2-100 حرف" }
    require(balanceIqd >= 0.0) { "الرصيد لا يمكن أن يكون سالباً" }
    val op = if (existing == null) "CREATE" else "UPDATE"
    val payload =
      JSONObject()
        .put("studentId", cleanId)
        .put("displayName", displayName.trim())
        .put("gradeLabel", gradeLabel.trim())
        .put("feeStatus", feeStatus)
        .put("balanceIqd", balanceIqd)
        .toString()
    val now = System.currentTimeMillis()
    syncEngine.enqueueMutation(
      schoolId = schoolId,
      actorUid = uid(),
      actorName = actorName(),
      actorRole = actorRole,
      collection = "student_billing_profiles",
      entityId = cleanId,
      operation = op,
      expectedVersion = existing?.version ?: 0L,
      payloadJson = payload,
      auditSummary = "تحديث الملف المالي للطالب: ${displayName.trim()} ($feeStatus)",
    ) {
      dao.upsertBillingProfile(
        LocalStudentBillingEntity(
          id = cleanId,
          schoolId = schoolId,
          studentId = cleanId,
          displayName = displayName.trim(),
          gradeLabel = gradeLabel.trim(),
          feeStatus = feeStatus,
          balanceIqd = balanceIqd,
          version = existing?.version ?: 1L,
          updatedByUid = uid(),
          syncState = if (existing == null) SyncState.PENDING_CREATE else SyncState.PENDING_UPDATE,
          updatedAtMillis = now,
        )
      )
    }
    syncEngine.syncNow(schoolId, isOnline)
  }

  suspend fun recordAttendance(
    schoolId: String,
    actorRole: SchoolRole,
    existing: LocalAttendanceEntity?,
    studentId: String,
    studentName: String,
    classId: String,
    dateIso: String,
    state: String,
    isOnline: Boolean,
  ): Result<Unit> = runCatching {
    val cleanDate = dateIso.trim()
    val docId = existing?.id ?: "att_${cleanDate}_${studentId}".replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
    val op = if (existing == null) "CREATE" else "UPDATE"
    val payload =
      JSONObject()
        .put("classId", classId)
        .put("studentId", studentId)
        .put("studentName", studentName)
        .put("dateIso", cleanDate)
        .put("state", state)
        .toString()
    val now = System.currentTimeMillis()
    syncEngine.enqueueMutation(
      schoolId = schoolId,
      actorUid = uid(),
      actorName = actorName(),
      actorRole = actorRole,
      collection = "attendance",
      entityId = docId,
      operation = op,
      expectedVersion = existing?.version ?: 0L,
      payloadJson = payload,
      auditSummary = "حضور الطالب $studentName ($cleanDate): $state",
    ) {
      dao.upsertAttendance(
        LocalAttendanceEntity(
          id = docId,
          schoolId = schoolId,
          classId = classId,
          studentId = studentId,
          studentName = studentName,
          dateIso = cleanDate,
          state = state,
          recordedByUid = uid(),
          version = existing?.version ?: 1L,
          syncState = if (existing == null) SyncState.PENDING_CREATE else SyncState.PENDING_UPDATE,
          updatedAtMillis = now,
        )
      )
    }
    syncEngine.syncNow(schoolId, isOnline)
  }

  suspend fun saveGrade(
    schoolId: String,
    actorRole: SchoolRole,
    existing: LocalGradeEntity?,
    studentId: String,
    studentName: String,
    classId: String,
    subject: String,
    score: Double,
    approve: Boolean,
    reviewNote: String,
    isOnline: Boolean,
  ): Result<Unit> = runCatching {
    require(score in 0.0..100.0) { "الدرجة يجب أن تكون بين 0 و 100" }
    val id = existing?.id ?: "grd_${UUID.randomUUID().toString().replace("-", "").take(10)}"
    val op =
      when {
        existing == null -> "CREATE"
        approve && !existing.isApproved -> "APPROVE"
        else -> "UPDATE"
      }
    val nextApproved = if (existing == null) false else (approve || existing.isApproved)
    val payload =
      JSONObject()
        .put("studentId", existing?.studentId ?: studentId)
        .put("studentName", existing?.studentName ?: studentName)
        .put("classId", existing?.classId ?: classId)
        .put("subject", existing?.subject ?: subject.trim())
        .put("teacherUid", existing?.teacherUid ?: uid())
        .put("score", score)
        .put("isApproved", nextApproved)
        .put("reviewNote", reviewNote.trim())
        .toString()
    val now = System.currentTimeMillis()
    syncEngine.enqueueMutation(
      schoolId = schoolId,
      actorUid = uid(),
      actorName = actorName(),
      actorRole = actorRole,
      collection = "grades",
      entityId = id,
      operation = op,
      expectedVersion = existing?.version ?: 0L,
      payloadJson = payload,
      auditSummary = "$op درجة $subject للطالب $studentName: $score",
    ) {
      dao.upsertGrade(
        LocalGradeEntity(
          id = id,
          schoolId = schoolId,
          studentId = existing?.studentId ?: studentId,
          studentName = existing?.studentName ?: studentName,
          classId = existing?.classId ?: classId,
          subject = existing?.subject ?: subject.trim(),
          teacherUid = existing?.teacherUid ?: uid(),
          score = score,
          isApproved = nextApproved,
          reviewNote = reviewNote.trim(),
          version = existing?.version ?: 1L,
          updatedByUid = uid(),
          syncState = if (existing == null) SyncState.PENDING_CREATE else SyncState.PENDING_UPDATE,
          updatedAtMillis = now,
        )
      )
    }
    syncEngine.syncNow(schoolId, isOnline)
  }

  suspend fun saveCalendarEvent(
    schoolId: String,
    actorRole: SchoolRole,
    existing: LocalCalendarEventEntity?,
    title: String,
    eventType: String,
    dateIso: String,
    timeSlot: String,
    classId: String,
    isOnline: Boolean,
  ): Result<Unit> = runCatching {
    require(title.trim().length in 2..140) { "عنوان الحدث 2-140 حرفاً" }
    val id = existing?.id ?: "cal_${UUID.randomUUID().toString().replace("-", "").take(10)}"
    val op = if (existing == null) "CREATE" else "UPDATE"
    val payload =
      JSONObject()
        .put("title", title.trim())
        .put("eventType", eventType)
        .put("dateIso", dateIso.trim())
        .put("timeSlot", timeSlot.trim())
        .put("classId", classId.trim().ifBlank { "ALL" })
        .toString()
    val now = System.currentTimeMillis()
    syncEngine.enqueueMutation(
      schoolId = schoolId,
      actorUid = uid(),
      actorName = actorName(),
      actorRole = actorRole,
      collection = "calendar_events",
      entityId = id,
      operation = op,
      expectedVersion = existing?.version ?: 0L,
      payloadJson = payload,
      auditSummary = "تقويم ($eventType): ${title.trim()}",
    ) {
      dao.upsertCalendarEvent(
        LocalCalendarEventEntity(
          id = id,
          schoolId = schoolId,
          title = title.trim(),
          eventType = eventType,
          dateIso = dateIso.trim(),
          timeSlot = timeSlot.trim(),
          classId = classId.trim().ifBlank { "ALL" },
          createdByUid = existing?.createdByUid ?: uid(),
          version = existing?.version ?: 1L,
          syncState = if (existing == null) SyncState.PENDING_CREATE else SyncState.PENDING_UPDATE,
          updatedAtMillis = now,
        )
      )
    }
    syncEngine.syncNow(schoolId, isOnline)
  }

  suspend fun saveFinanceRecord(
    schoolId: String,
    actorRole: SchoolRole,
    existing: LocalFinanceEntity?,
    type: String,
    amountIqd: Double,
    category: String,
    description: String,
    approve: Boolean,
    isOnline: Boolean,
  ): Result<Unit> = runCatching {
    require(amountIqd > 0.0) { "المبلغ يجب أن يكون أكبر من 0 دينار" }
    val id = existing?.id ?: "fin_${UUID.randomUUID().toString().replace("-", "").take(10)}"
    val op =
      when {
        existing == null -> "CREATE"
        approve && !existing.isApproved -> "APPROVE"
        else -> "UPDATE"
      }
    val payload =
      JSONObject()
        .put("type", existing?.type ?: type)
        .put("amountIqd", existing?.amountIqd ?: amountIqd)
        .put("category", category.trim())
        .put("description", description.trim())
        .put("isApproved", if (existing == null) false else (approve || existing.isApproved))
        .toString()
    val now = System.currentTimeMillis()
    syncEngine.enqueueMutation(
      schoolId = schoolId,
      actorUid = uid(),
      actorName = actorName(),
      actorRole = actorRole,
      collection = "finance_records",
      entityId = id,
      operation = op,
      expectedVersion = existing?.version ?: 0L,
      payloadJson = payload,
      auditSummary = "$op قيد مالي ($type): ${amountIqd.toLong()} د.ع - ${category.trim()}",
    ) {
      dao.upsertFinanceRecord(
        LocalFinanceEntity(
          id = id,
          schoolId = schoolId,
          type = existing?.type ?: type,
          amountIqd = existing?.amountIqd ?: amountIqd,
          category = category.trim(),
          description = description.trim(),
          isApproved = if (existing == null) false else (approve || existing.isApproved),
          approvedByUid = if (approve) uid() else existing?.approvedByUid.orEmpty(),
          createdByUid = existing?.createdByUid ?: uid(),
          version = existing?.version ?: 1L,
          syncState = if (existing == null) SyncState.PENDING_CREATE else SyncState.PENDING_UPDATE,
          updatedAtMillis = now,
        )
      )
    }
    syncEngine.syncNow(schoolId, isOnline)
  }

  suspend fun saveEduMaterial(
    schoolId: String,
    actorRole: SchoolRole,
    existing: LocalEduMaterialEntity?,
    classId: String,
    subject: String,
    materialType: String,
    title: String,
    body: String,
    isSchoolWide: Boolean,
    status: String,
    isOnline: Boolean,
  ): Result<Unit> = runCatching {
    require(title.trim().length in 2..150) { "العنوان 2-150 حرفاً" }
    val id = existing?.id ?: "edu_${UUID.randomUUID().toString().replace("-", "").take(10)}"
    val op = if (existing == null) "CREATE" else if (status == "ARCHIVED") "ARCHIVE" else "UPDATE"
    val effectiveSchoolWide = if (actorRole == SchoolRole.TEACHER) false else isSchoolWide
    val payload =
      JSONObject()
        .put("teacherUid", existing?.teacherUid ?: uid())
        .put("classId", existing?.classId ?: classId.trim().ifBlank { "ALL" })
        .put("subject", existing?.subject ?: subject.trim())
        .put("materialType", materialType)
        .put("title", title.trim())
        .put("body", body.trim())
        .put("isSchoolWide", effectiveSchoolWide)
        .put("status", status)
        .toString()
    val now = System.currentTimeMillis()
    syncEngine.enqueueMutation(
      schoolId = schoolId,
      actorUid = uid(),
      actorName = actorName(),
      actorRole = actorRole,
      collection = "edu_materials",
      entityId = id,
      operation = op,
      expectedVersion = existing?.version ?: 0L,
      payloadJson = payload,
      auditSummary = "محتوى تعليمي ($materialType): ${title.trim()}",
    ) {
      dao.upsertEduMaterial(
        LocalEduMaterialEntity(
          id = id,
          schoolId = schoolId,
          teacherUid = existing?.teacherUid ?: uid(),
          classId = existing?.classId ?: classId.trim().ifBlank { "ALL" },
          subject = existing?.subject ?: subject.trim(),
          materialType = materialType,
          title = title.trim(),
          body = body.trim(),
          isSchoolWide = effectiveSchoolWide,
          status = status,
          version = existing?.version ?: 1L,
          updatedByUid = uid(),
          syncState = if (existing == null) SyncState.PENDING_CREATE else SyncState.PENDING_UPDATE,
          updatedAtMillis = now,
        )
      )
    }
    syncEngine.syncNow(schoolId, isOnline)
  }

  suspend fun saveDigitalOfficeDoc(
    schoolId: String,
    actorRole: SchoolRole,
    existing: LocalDigitalOfficeDocEntity?,
    docType: String,
    category: String,
    refNumber: String,
    title: String,
    body: String,
    counterparty: String,
    trackingStatus: String,
    isCircular: Boolean,
    isOnline: Boolean,
  ): Result<Unit> = runCatching {
    require(title.trim().length in 2..150) { "عنوان الكتاب يجب أن يكون 2-150 حرفاً" }
    val id = existing?.id ?: "dso_${UUID.randomUUID().toString().replace("-", "").take(10)}"
    val op = if (existing == null) "CREATE" else if (docType == "ARCHIVE" || trackingStatus == "ARCHIVED") "ARCHIVE" else "UPDATE"
    val effectiveCategory = if (actorRole == SchoolRole.ACCOUNTANT) "FINANCE" else category
    val payload =
      JSONObject()
        .put("docType", docType)
        .put("category", effectiveCategory)
        .put("refNumber", refNumber.trim())
        .put("title", title.trim())
        .put("body", body.trim())
        .put("counterparty", counterparty.trim())
        .put("trackingStatus", trackingStatus)
        .put("isCircular", isCircular)
        .toString()
    val now = System.currentTimeMillis()
    syncEngine.enqueueMutation(
      schoolId = schoolId,
      actorUid = uid(),
      actorName = actorName(),
      actorRole = actorRole,
      collection = "digital_office_docs",
      entityId = id,
      operation = op,
      expectedVersion = existing?.version ?: 0L,
      payloadJson = payload,
      auditSummary = "المكتب الرقمي ($docType): ${title.trim()}",
    ) {
      dao.upsertDigitalOfficeDoc(
        LocalDigitalOfficeDocEntity(
          id = id,
          schoolId = schoolId,
          docType = docType,
          category = effectiveCategory,
          refNumber = refNumber.trim(),
          title = title.trim(),
          body = body.trim(),
          counterparty = counterparty.trim(),
          trackingStatus = trackingStatus,
          isCircular = isCircular,
          createdByUid = existing?.createdByUid ?: uid(),
          version = existing?.version ?: 1L,
          syncState = if (existing == null) SyncState.PENDING_CREATE else SyncState.PENDING_UPDATE,
          updatedAtMillis = now,
        )
      )
    }
    syncEngine.syncNow(schoolId, isOnline)
  }

  // --- Online Governance Operations (Catalog Subject, Member Assignment, Tech Delegation) ---
  suspend fun addSubjectToCatalog(schoolId: String, subjectName: String): Result<Unit> {
    val cleanSub = subjectName.trim()
    val path = "schools/$schoolId/settings/academic_catalog"
    return try {
      val actor = uid()
      require(cleanSub.length in 1..50) { "اسم المادة يجب أن يكون 1-50 حرفاً" }
      val catRef = firestore.document(path)
      val snap = catRef.get(Source.SERVER).await()
      val existingMap =
        (snap.get("subjectMap") as? Map<*, *>)
          ?.entries
          ?.mapNotNull { (k, v) -> if (k is String && v is Boolean) k to v else null }
          ?.toMap()
          ?: emptyMap()
      val nextVer = (snap.getLong("version") ?: 1L) + 1L
      val auditId = "aud_subj_${UUID.randomUUID().toString().replace("-", "").take(12)}"
      val batch = firestore.batch()
      batch.update(
        catRef,
        mapOf(
          "subjectMap" to (existingMap + (cleanSub to true)),
          "lastAddedSubject" to cleanSub,
          "version" to nextVer,
          "updatedByUid" to actor,
          "lastAuditId" to auditId,
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      )
      batch.set(
        firestore.collection("schools").document(schoolId).collection("audit_logs").document(auditId),
        mapOf(
          "schoolId" to schoolId,
          "actorUid" to actor,
          "actorName" to actorName(),
          "actorRole" to SchoolRole.PRINCIPAL.name,
          "actionType" to "UPDATE",
          "targetCollection" to "settings",
          "targetId" to "academic_catalog",
          "outcome" to "SUCCESS",
          "summary" to "Added subject '$cleanSub' to catalog",
          "timestamp" to FieldValue.serverTimestamp(),
        ),
      )
      batch.commit().await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.UPDATE, path)
      Result.failure(e)
    }
  }

  suspend fun readAcademicCatalog(schoolId: String): Result<Pair<List<String>, List<String>>> {
    val path = "schools/$schoolId/settings/academic_catalog"
    return try {
      val snap = firestore.document(path).get().await()
      val classes = (snap.get("classMap") as? Map<*, *>)?.keys?.filterIsInstance<String>()?.sorted() ?: emptyList()
      val subjects = (snap.get("subjectMap") as? Map<*, *>)?.keys?.filterIsInstance<String>()?.sorted() ?: emptyList()
      Result.success(classes to subjects)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.GET, path)
      Result.failure(e)
    }
  }

  suspend fun grantTechDelegation(
    schoolId: String,
    techUid: String,
    scopes: List<String>,
    durationHours: Int,
  ): Result<Unit> {
    val path = "schools/$schoolId/tech_delegations/$techUid"
    return try {
      val actor = uid()
      require(scopes.isNotEmpty() && scopes.size <= 4) { "اختر بين 1 و 4 صلاحيات تفويض" }
      val auditId = "aud_del_${UUID.randomUUID().toString().replace("-", "").take(12)}"
      val startsAt = Timestamp(Date(System.currentTimeMillis() - 1000L))
      val expiresAt = Timestamp(Date(System.currentTimeMillis() + durationHours.coerceIn(1, 72) * 3600_000L))
      val schoolRef = firestore.collection("schools").document(schoolId)
      val batch = firestore.batch()
      batch.set(
        schoolRef.collection("tech_delegations").document(techUid),
        mapOf(
          "schoolId" to schoolId,
          "techUid" to techUid,
          "grantedByUid" to actor,
          "active" to true,
          "startsAt" to startsAt,
          "expiresAt" to expiresAt,
          "allowedScopes" to scopes,
          "lastAuditId" to auditId,
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      )
      batch.set(
        schoolRef.collection("audit_logs").document(auditId),
        mapOf(
          "schoolId" to schoolId,
          "actorUid" to actor,
          "actorName" to actorName(),
          "actorRole" to SchoolRole.PRINCIPAL.name,
          "actionType" to "DELEGATE",
          "targetCollection" to "tech_delegations",
          "targetId" to techUid,
          "outcome" to "SUCCESS",
          "summary" to "Granted timed delegation (${durationHours}h) for ${scopes.joinToString(",")}",
          "timestamp" to FieldValue.serverTimestamp(),
        ),
      )
      batch.commit().await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.WRITE, path)
      Result.failure(e)
    }
  }

  suspend fun updateMemberStatusAndAssignments(
    schoolId: String,
    member: LocalMemberEntity,
    newRole: SchoolRole,
    isActive: Boolean,
    assignedClassIds: List<String>,
    assignedSubjects: List<String>,
  ): Result<Unit> {
    val path = "schools/$schoolId/members/${member.uid}"
    return try {
      val actor = uid()
      val nextVer = member.version + 1L
      val auditId = "aud_mem_${UUID.randomUUID().toString().replace("-", "").take(12)}"
      val schoolRef = firestore.collection("schools").document(schoolId)
      val batch = firestore.batch()
      batch.update(
        schoolRef.collection("members").document(member.uid),
        mapOf(
          "role" to newRole.name,
          "isActive" to isActive,
          "assignedClassIds" to assignedClassIds.distinct(),
          "assignedSubjects" to assignedSubjects.distinct(),
          "version" to nextVer,
          "lastAuditId" to auditId,
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      )
      batch.update(
        firestore.collection("school_memberships").document(member.uid),
        mapOf(
          "role" to newRole.name,
          "isActive" to isActive,
          "version" to nextVer,
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      )
      batch.set(
        schoolRef.collection("audit_logs").document(auditId),
        mapOf(
          "schoolId" to schoolId,
          "actorUid" to actor,
          "actorName" to actorName(),
          "actorRole" to SchoolRole.PRINCIPAL.name,
          "actionType" to if (!isActive) "REVOKE" else "UPDATE",
          "targetCollection" to "members",
          "targetId" to member.uid,
          "outcome" to "SUCCESS",
          "summary" to "Updated member ${member.uid} -> ${newRole.name} (active=$isActive)",
          "timestamp" to FieldValue.serverTimestamp(),
        ),
      )
      batch.commit().await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.UPDATE, path)
      Result.failure(e)
    }
  }
}
