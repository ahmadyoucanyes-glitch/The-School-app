package com.example.data.sync

import android.util.Log
import androidx.room.withTransaction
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
import com.example.data.local.LocalStudentBillingEntity
import com.example.data.local.LocalStudentEntity
import com.example.data.local.OutboxStatus
import com.example.data.local.SchoolLocalDatabase
import com.example.data.local.SyncConflictEntity
import com.example.data.local.SyncOutboxEntity
import com.example.data.local.SyncState
import com.example.data.model.SchoolRole
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.snapshots
import java.util.UUID
import kotlin.math.min
import kotlin.math.pow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import org.json.JSONObject

data class SyncTelemetry(
  val isSyncing: Boolean = false,
  val lastSyncedAtMillis: Long? = null,
  val lastMessage: String? = null,
  val lastError: String? = null,
)

class SyncEngine(
  private val localDb: SchoolLocalDatabase,
  private val firestore: FirebaseFirestore,
  private val auth: FirebaseAuth,
) {
  private val dao = localDb.schoolDataDao()
  private val queueDao = localDb.syncQueueDao()
  private val syncMutex = Mutex()
  private val pullJobs = mutableListOf<Job>()

  private val _telemetry = MutableStateFlow(SyncTelemetry())
  val telemetry: StateFlow<SyncTelemetry> = _telemetry.asStateFlow()

  suspend fun purgeOtherSchools(activeSchoolId: String) {
    localDb.withTransaction {
      dao.purgeOtherSchoolStudents(activeSchoolId)
      dao.purgeOtherSchoolBilling(activeSchoolId)
      dao.purgeOtherSchoolClasses(activeSchoolId)
      dao.purgeOtherSchoolMembers(activeSchoolId)
      dao.purgeOtherSchoolAttendance(activeSchoolId)
      dao.purgeOtherSchoolGrades(activeSchoolId)
      dao.purgeOtherSchoolCalendar(activeSchoolId)
      dao.purgeOtherSchoolFinance(activeSchoolId)
      dao.purgeOtherSchoolEdu(activeSchoolId)
      dao.purgeOtherSchoolDso(activeSchoolId)
      dao.purgeOtherSchoolAudits(activeSchoolId)
      queueDao.purgeOtherSchoolOutbox(activeSchoolId)
      queueDao.purgeOtherSchoolConflicts(activeSchoolId)
    }
  }

  suspend fun purgeAllLocalData() {
    purgeOtherSchools("__EMPTY_TENANT__")
  }

  /**
   * Queues any local mutation inside a single atomic Room transaction.
   * Local state stays PENDING_CREATE or PENDING_UPDATE until server batch.commit() succeeds.
   */
  suspend fun enqueueMutation(
    schoolId: String,
    actorUid: String,
    actorName: String,
    actorRole: SchoolRole,
    collection: String,
    entityId: String,
    operation: String,
    expectedVersion: Long,
    payloadJson: String,
    auditSummary: String,
    applyLocalEntity: suspend () -> Unit,
  ) {
    val now = System.currentTimeMillis()
    val outboxId = "out_${UUID.randomUUID().toString().replace("-", "").take(14)}"
    val auditId = "aud_${UUID.randomUUID().toString().replace("-", "").take(14)}"

    localDb.withTransaction {
      val priorUpdates =
        if (operation != "CREATE" && operation != "RESOLVE_CONFLICT") {
          queueDao.countPendingUpdatesForEntity(schoolId, collection, entityId).toLong()
        } else {
          0L
        }
      val effectiveExpectedVersion = expectedVersion + priorUpdates
      applyLocalEntity()
      queueDao.upsertOutbox(
        SyncOutboxEntity(
          outboxId = outboxId,
          schoolId = schoolId,
          actorUid = actorUid,
          actorRole = actorRole.name,
          actorName = actorName,
          entityCollection = collection,
          entityId = entityId,
          operation = operation,
          expectedVersion = effectiveExpectedVersion,
          payloadJson = payloadJson,
          auditId = auditId,
          auditSummary = auditSummary.take(280),
          status = OutboxStatus.PENDING,
          retryCount = 0,
          nextRetryAtMillis = 0L,
          lastError = null,
          createdAtMillis = now,
          updatedAtMillis = now,
        )
      )
      dao.upsertAuditLog(
        LocalAuditLogEntity(
          id = auditId,
          schoolId = schoolId,
          actorUid = actorUid,
          actorName = actorName,
          actorRole = actorRole.name,
          actionType = operation,
          targetCollection = collection,
          targetId = entityId,
          outcome = "LOCAL_PENDING",
          summary = "[بانتظار المزامنة] $auditSummary",
          timestampMillis = now,
          isServerConfirmed = false,
        )
      )
    }
  }

  suspend fun syncNow(schoolId: String, isOnline: Boolean) {
    if (!isOnline || auth.currentUser == null) return

    syncMutex.withLock {
      _telemetry.value = _telemetry.value.copy(isSyncing = true, lastError = null)
      try {
        queueDao.recoverInFlight(schoolId)
        val now = System.currentTimeMillis()
        while (true) {
          val batchCandidates = queueDao.getReadyBatch(schoolId, nowMillis = System.currentTimeMillis(), limit = 10)
          if (batchCandidates.isEmpty()) break

          // Execute at most ONE pending mutation per entity per batch pass so sequential offline edits
          // on the same document commit in strict FIFO order without false self-conflicts.
          val seenEntities = mutableSetOf<String>()
          val distinctBatch = mutableListOf<SyncOutboxEntity>()
          for (candidate in batchCandidates) {
            val key = "${candidate.entityCollection}/${candidate.entityId}"
            if (seenEntities.add(key)) {
              distinctBatch += candidate
              if (distinctBatch.size >= 5) break
            }
          }

          val classCreates = distinctBatch.filter { it.entityCollection == "classes" && it.operation == "CREATE" }
          val regularItems = distinctBatch.filterNot { it.entityCollection == "classes" && it.operation == "CREATE" }

          var madeProgress = false
          for (classItem in classCreates) {
            if (processClassCreate(classItem)) madeProgress = true
          }

          if (regularItems.isNotEmpty()) {
            if (processRegularChunk(schoolId, regularItems)) madeProgress = true
          }

          if (!madeProgress) break
        }
        _telemetry.value =
          _telemetry.value.copy(
            isSyncing = false,
            lastSyncedAtMillis = System.currentTimeMillis(),
            lastMessage = "تمت المزامنة مع الخادم بنجاح.",
          )
      } catch (e: CancellationException) {
        _telemetry.value = _telemetry.value.copy(isSyncing = false)
        throw e
      } catch (e: Exception) {
        Log.w("SyncEngine", "Sync pass interrupted: ${e.message}")
        _telemetry.value =
          _telemetry.value.copy(isSyncing = false, lastError = e.localizedMessage ?: "تعذرت المزامنة")
      }
    }
  }

  private suspend fun processClassCreate(item: SyncOutboxEntity): Boolean {
    queueDao.upsertOutbox(item.copy(status = OutboxStatus.IN_FLIGHT, updatedAtMillis = System.currentTimeMillis()))
    val schoolRef = firestore.collection("schools").document(item.schoolId)
    val classRef = schoolRef.collection("classes").document(item.entityId)
    val catRef = schoolRef.collection("settings").document("academic_catalog")
    try {
      val existingClass = classRef.get(Source.SERVER).await()
      if (existingClass.exists()) {
        recordConflict(item, existingClass)
        return false
      }
      var catSnap = catRef.get(Source.SERVER).await()
      if (!catSnap.exists()) {
        val initAuditId = "aud_catinit_${UUID.randomUUID().toString().replace("-", "").take(10)}"
        val initBatch = firestore.batch()
        initBatch.set(
          catRef,
          mapOf(
            "schoolId" to item.schoolId,
            "classMap" to emptyMap<String, Boolean>(),
            "subjectMap" to emptyMap<String, Boolean>(),
            "version" to 1L,
            "updatedByUid" to item.actorUid,
            "lastAuditId" to initAuditId,
            "updatedAt" to FieldValue.serverTimestamp(),
          ),
        )
        initBatch.set(
          schoolRef.collection("audit_logs").document(initAuditId),
          mapOf(
            "schoolId" to item.schoolId,
            "actorUid" to item.actorUid,
            "actorName" to item.actorName,
            "actorRole" to item.actorRole,
            "actionType" to "CREATE",
            "targetCollection" to "settings",
            "targetId" to "academic_catalog",
            "outcome" to "SUCCESS",
            "summary" to "Initialized academic catalog",
            "timestamp" to FieldValue.serverTimestamp(),
          ),
        )
        initBatch.commit().await()
        catSnap = catRef.get(Source.SERVER).await()
      }

      val existingClassMap =
        (catSnap.get("classMap") as? Map<*, *>)
          ?.entries
          ?.mapNotNull { (k, v) -> if (k is String && v is Boolean) k to v else null }
          ?.toMap()
          ?: emptyMap()
      val nextCatVersion = (catSnap.getLong("version") ?: 1L) + 1L
      val catAuditId = "aud_cat_${UUID.randomUUID().toString().replace("-", "").take(12)}"

      val classPayload =
        SyncPayloadMapper.buildFirestoreWriteMap(
          collection = "classes",
          schoolId = item.schoolId,
          entityId = item.entityId,
          actorUid = item.actorUid,
          operation = "CREATE",
          targetVersion = 1L,
          auditId = item.auditId,
          payloadJson = item.payloadJson,
        )

      val batch = firestore.batch()
      batch.set(classRef, classPayload)
      batch.update(
        catRef,
        mapOf(
          "classMap" to (existingClassMap + (item.entityId to true)),
          "lastAddedClassId" to item.entityId,
          "version" to nextCatVersion,
          "updatedByUid" to item.actorUid,
          "lastAuditId" to catAuditId,
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      )
      batch.set(
        schoolRef.collection("audit_logs").document(item.auditId),
        buildAuditMap(item),
      )
      batch.set(
        schoolRef.collection("audit_logs").document(catAuditId),
        mapOf(
          "schoolId" to item.schoolId,
          "actorUid" to item.actorUid,
          "actorName" to item.actorName,
          "actorRole" to item.actorRole,
          "actionType" to "UPDATE",
          "targetCollection" to "settings",
          "targetId" to "academic_catalog",
          "outcome" to "SUCCESS",
          "summary" to "Registered class ${item.entityId} in catalog",
          "timestamp" to FieldValue.serverTimestamp(),
        ),
      )
      batch.commit().await()
      markSyncedLocally(item, newVersion = 1L)
      return true
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleItemFailure(item, e)
      return false
    }
  }

  private suspend fun processRegularChunk(schoolId: String, chunk: List<SyncOutboxEntity>): Boolean {
    val schoolRef = firestore.collection("schools").document(schoolId)
    val safeItems = mutableListOf<Pair<SyncOutboxEntity, Long>>()

    // 1. Pre-write Server Version Check to detect conflicts BEFORE writing
    for (item in chunk) {
      queueDao.upsertOutbox(item.copy(status = OutboxStatus.IN_FLIGHT, updatedAtMillis = System.currentTimeMillis()))
      val docRef = schoolRef.collection(item.entityCollection).document(item.entityId)
      try {
        val serverSnap = docRef.get(Source.SERVER).await()
        if (item.operation == "CREATE") {
          if (serverSnap.exists()) {
            recordConflict(item, serverSnap)
          } else {
            safeItems += item to 1L
          }
        } else {
          if (!serverSnap.exists()) {
            handleItemFailure(item, IllegalStateException("السجل غير موجود على الخادم."))
          } else {
            val serverVer = serverSnap.getLong("version") ?: 1L
            if (serverVer > item.expectedVersion) {
              recordConflict(item, serverSnap)
            } else {
              safeItems += item to (serverVer + 1L)
            }
          }
        }
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        handleItemFailure(item, e)
      }
    }

    if (safeItems.isEmpty()) return false

    // 2. Atomic batch commit for verified non-conflicting items (<= 5 items + <= 5 audit_logs = <= 10 docs)
    val batch = firestore.batch()
    safeItems.forEach { (item, targetVersion) ->
      val docRef = schoolRef.collection(item.entityCollection).document(item.entityId)
      val payloadMap =
        SyncPayloadMapper.buildFirestoreWriteMap(
          collection = item.entityCollection,
          schoolId = schoolId,
          entityId = item.entityId,
          actorUid = item.actorUid,
          operation = item.operation,
          targetVersion = targetVersion,
          auditId = item.auditId,
          payloadJson = item.payloadJson,
        )
      if (item.operation == "CREATE") {
        batch.set(docRef, payloadMap)
      } else {
        batch.update(docRef, payloadMap)
      }
      batch.set(schoolRef.collection("audit_logs").document(item.auditId), buildAuditMap(item))
    }

    return try {
      batch.commit().await()
      safeItems.forEach { (item, targetVersion) ->
        markSyncedLocally(item, newVersion = targetVersion)
      }
      true
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      // Check each item individually for race-condition version conflicts or rule denials
      for ((item, _) in safeItems) {
        handleItemFailure(item, e)
      }
      false
    }
  }

  private fun buildAuditMap(item: SyncOutboxEntity): Map<String, Any> {
    return mapOf(
      "schoolId" to item.schoolId,
      "actorUid" to item.actorUid,
      "actorName" to item.actorName,
      "actorRole" to item.actorRole,
      "actionType" to item.operation,
      "targetCollection" to item.entityCollection,
      "targetId" to item.entityId,
      "outcome" to if (item.operation == "RESOLVE_CONFLICT") "CONFLICT" else "SUCCESS",
      "summary" to item.auditSummary,
      "timestamp" to FieldValue.serverTimestamp(),
    )
  }

  private suspend fun recordConflict(item: SyncOutboxEntity, serverSnap: DocumentSnapshot) {
    val serverVer = serverSnap.getLong("version") ?: 1L
    val conflictId = "conf_${UUID.randomUUID().toString().replace("-", "").take(12)}"
    val serverJson = SyncPayloadMapper.snapshotToJson(serverSnap)

    localDb.withTransaction {
      queueDao.upsertOutbox(
        item.copy(
          status = OutboxStatus.CONFLICT,
          lastError = "تعارض إصدار: المحلي v${item.expectedVersion} مقابل الخادم v$serverVer",
          updatedAtMillis = System.currentTimeMillis(),
        )
      )
      queueDao.upsertConflict(
        SyncConflictEntity(
          conflictId = conflictId,
          schoolId = item.schoolId,
          outboxId = item.outboxId,
          entityCollection = item.entityCollection,
          entityId = item.entityId,
          localExpectedVersion = item.expectedVersion,
          serverVersion = serverVer,
          localPayloadJson = item.payloadJson,
          serverPayloadJson = serverJson,
          summary = item.auditSummary,
          resolved = false,
          resolutionChoice = null,
          createdAtMillis = System.currentTimeMillis(),
        )
      )
      markEntitySyncState(item.entityCollection, item.entityId, SyncState.CONFLICT, null)
    }

    // Write verified CONFLICT_DETECTED entry to server audit_logs (Case 3 in firestore.rules)
    try {
      if (serverVer > item.expectedVersion) {
        val confAuditId = "aud_conf_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        firestore
          .collection("schools")
          .document(item.schoolId)
          .collection("audit_logs")
          .document(confAuditId)
          .set(
            mapOf(
              "schoolId" to item.schoolId,
              "actorUid" to item.actorUid,
              "actorName" to item.actorName,
              "actorRole" to item.actorRole,
              "actionType" to "CONFLICT_DETECTED",
              "targetCollection" to item.entityCollection,
              "targetId" to item.entityId,
              "outcome" to "CONFLICT",
              "expectedVersion" to item.expectedVersion,
              "summary" to "Version conflict on ${item.entityCollection}/${item.entityId} (local v${item.expectedVersion} < server v$serverVer)",
              "timestamp" to FieldValue.serverTimestamp(),
            )
          )
          .await()
      }
    } catch (e: Exception) {
      Log.w("SyncEngine", "Conflict audit log skipped: ${e.message}")
    }
  }

  suspend fun resolveConflict(conflictId: String, keepLocal: Boolean, isOnline: Boolean): Result<Unit> {
    return try {
      val conflict =
        queueDao.getConflictById(conflictId)
          ?: return Result.failure(IllegalArgumentException("Conflict not found"))
      val outbox = queueDao.getOutboxById(conflict.outboxId)

      if (keepLocal && outbox != null) {
        val newAuditId = "aud_res_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        localDb.withTransaction {
          queueDao.upsertConflict(
            conflict.copy(resolved = true, resolutionChoice = "KEEP_LOCAL")
          )
          queueDao.upsertOutbox(
            outbox.copy(
              operation = "RESOLVE_CONFLICT",
              expectedVersion = conflict.serverVersion,
              auditId = newAuditId,
              auditSummary = "حل تعارض (اعتماد المحلي): ${conflict.summary}".take(280),
              status = OutboxStatus.PENDING,
              retryCount = 0,
              nextRetryAtMillis = 0L,
              lastError = null,
              updatedAtMillis = System.currentTimeMillis(),
            )
          )
          markEntitySyncState(conflict.entityCollection, conflict.entityId, SyncState.PENDING_UPDATE, null)
        }
        syncNow(conflict.schoolId, isOnline)
      } else {
        // ACCEPT_SERVER: apply server snapshot into Room and mark SYNCED
        localDb.withTransaction {
          applyServerJsonToLocal(
            collection = conflict.entityCollection,
            schoolId = conflict.schoolId,
            entityId = conflict.entityId,
            serverJson = conflict.serverPayloadJson,
            serverVersion = conflict.serverVersion,
          )
          queueDao.upsertConflict(
            conflict.copy(resolved = true, resolutionChoice = "ACCEPT_SERVER")
          )
          if (outbox != null) {
            queueDao.upsertOutbox(
              outbox.copy(status = OutboxStatus.DONE, updatedAtMillis = System.currentTimeMillis())
            )
          }
        }
      }
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Result.failure(e)
    }
  }

  suspend fun retryFailedItem(outboxId: String, isOnline: Boolean) {
    val item = queueDao.getOutboxById(outboxId) ?: return
    queueDao.upsertOutbox(
      item.copy(
        status = OutboxStatus.PENDING,
        retryCount = 0,
        nextRetryAtMillis = 0L,
        lastError = null,
        updatedAtMillis = System.currentTimeMillis(),
      )
    )
    syncNow(item.schoolId, isOnline)
  }

  suspend fun discardOutboxItem(outboxId: String) {
    queueDao.deleteOutbox(outboxId)
  }

  private suspend fun markSyncedLocally(item: SyncOutboxEntity, newVersion: Long) {
    localDb.withTransaction {
      queueDao.upsertOutbox(
        item.copy(
          status = OutboxStatus.DONE,
          lastError = null,
          updatedAtMillis = System.currentTimeMillis(),
        )
      )
      markEntitySyncState(item.entityCollection, item.entityId, SyncState.SYNCED, newVersion)
      dao.upsertAuditLog(
        LocalAuditLogEntity(
          id = item.auditId,
          schoolId = item.schoolId,
          actorUid = item.actorUid,
          actorName = item.actorName,
          actorRole = item.actorRole,
          actionType = item.operation,
          targetCollection = item.entityCollection,
          targetId = item.entityId,
          outcome = "SUCCESS",
          summary = item.auditSummary,
          timestampMillis = System.currentTimeMillis(),
          isServerConfirmed = true,
        )
      )
    }
  }

  private suspend fun handleItemFailure(item: SyncOutboxEntity, error: Exception) {
    val fEx =
      generateSequence<Throwable>(error) { it.cause }
        .filterIsInstance<FirebaseFirestoreException>()
        .firstOrNull()
    val isPermanent =
      fEx?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED ||
        fEx?.code == FirebaseFirestoreException.Code.INVALID_ARGUMENT ||
        error is IllegalStateException

    if (isPermanent) {
      // Check if PERMISSION_DENIED was caused by a concurrent version bump between pre-check and commit
      if (fEx?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED && item.operation != "CREATE") {
        try {
          val latestSnap =
            firestore
              .collection("schools")
              .document(item.schoolId)
              .collection(item.entityCollection)
              .document(item.entityId)
              .get(Source.SERVER)
              .await()
          if (latestSnap.exists()) {
            val serverVer = latestSnap.getLong("version") ?: 1L
            if (serverVer > item.expectedVersion) {
              recordConflict(item, latestSnap)
              return
            }
          }
        } catch (_: Exception) {
          // Proceed to permanent auth failure recording
        }
      }
      handleFirestoreError(error, OperationType.WRITE, "schools/${item.schoolId}/${item.entityCollection}/${item.entityId}")
      queueDao.upsertOutbox(
        item.copy(
          status = OutboxStatus.FAILED_AUTH,
          lastError = fEx?.message ?: error.localizedMessage ?: "رفض من قواعد الأمان",
          updatedAtMillis = System.currentTimeMillis(),
        )
      )
    } else {
      val nextRetryCount = item.retryCount + 1
      val delayMs = min(300_000L, (2.0.pow(nextRetryCount.coerceAtMost(7)).toLong()) * 1000L)
      queueDao.upsertOutbox(
        item.copy(
          status = OutboxStatus.RETRY_WAIT,
          retryCount = nextRetryCount,
          nextRetryAtMillis = System.currentTimeMillis() + delayMs,
          lastError = fEx?.message ?: error.localizedMessage ?: "بانتظار استقرار الشبكة",
          updatedAtMillis = System.currentTimeMillis(),
        )
      )
    }
  }

  private suspend fun markEntitySyncState(
    collection: String,
    id: String,
    state: String,
    version: Long?,
  ) {
    when (collection) {
      "students" ->
        dao.getStudentById(id)?.let {
          dao.upsertStudent(it.copy(syncState = state, version = version ?: it.version))
        }
      "student_billing_profiles" ->
        dao.getBillingById(id)?.let {
          dao.upsertBillingProfile(it.copy(syncState = state, version = version ?: it.version))
        }
      "classes" ->
        dao.getClassById(id)?.let {
          dao.upsertClass(it.copy(syncState = state, version = version ?: it.version))
        }
      "attendance" ->
        dao.getAttendanceById(id)?.let {
          dao.upsertAttendance(it.copy(syncState = state, version = version ?: it.version))
        }
      "grades" ->
        dao.getGradeById(id)?.let {
          dao.upsertGrade(it.copy(syncState = state, version = version ?: it.version))
        }
      "calendar_events" ->
        dao.getCalendarById(id)?.let {
          dao.upsertCalendarEvent(it.copy(syncState = state, version = version ?: it.version))
        }
      "finance_records" ->
        dao.getFinanceById(id)?.let {
          dao.upsertFinanceRecord(it.copy(syncState = state, version = version ?: it.version))
        }
      "edu_materials" ->
        dao.getEduById(id)?.let {
          dao.upsertEduMaterial(it.copy(syncState = state, version = version ?: it.version))
        }
      "digital_office_docs" ->
        dao.getDigitalOfficeById(id)?.let {
          dao.upsertDigitalOfficeDoc(it.copy(syncState = state, version = version ?: it.version))
        }
    }
  }

  private suspend fun applyServerJsonToLocal(
    collection: String,
    schoolId: String,
    entityId: String,
    serverJson: String,
    serverVersion: Long,
  ) {
    val j = JSONObject(serverJson)
    val now = System.currentTimeMillis()
    when (collection) {
      "students" ->
        dao.upsertStudent(
          LocalStudentEntity(
            id = entityId,
            schoolId = schoolId,
            classId = j.optString("classId"),
            fullName = j.optString("fullName"),
            status = j.optString("status", "ACTIVE"),
            version = serverVersion,
            updatedByUid = j.optString("updatedByUid"),
            syncState = SyncState.SYNCED,
            updatedAtMillis = now,
          )
        )
      "student_billing_profiles" ->
        dao.upsertBillingProfile(
          LocalStudentBillingEntity(
            id = entityId,
            schoolId = schoolId,
            studentId = j.optString("studentId", entityId),
            displayName = j.optString("displayName"),
            gradeLabel = j.optString("gradeLabel"),
            feeStatus = j.optString("feeStatus", "UNPAID"),
            balanceIqd = j.optDouble("balanceIqd", 0.0),
            version = serverVersion,
            updatedByUid = j.optString("updatedByUid"),
            syncState = SyncState.SYNCED,
            updatedAtMillis = now,
          )
        )
      "classes" ->
        dao.upsertClass(
          LocalClassEntity(
            id = entityId,
            schoolId = schoolId,
            classId = j.optString("classId", entityId),
            gradeName = j.optString("gradeName"),
            sectionName = j.optString("sectionName"),
            version = serverVersion,
            syncState = SyncState.SYNCED,
            updatedAtMillis = now,
          )
        )
      "attendance" ->
        dao.upsertAttendance(
          LocalAttendanceEntity(
            id = entityId,
            schoolId = schoolId,
            classId = j.optString("classId"),
            studentId = j.optString("studentId"),
            studentName = j.optString("studentName"),
            dateIso = j.optString("dateIso"),
            state = j.optString("state", "PRESENT"),
            recordedByUid = j.optString("recordedByUid"),
            version = serverVersion,
            syncState = SyncState.SYNCED,
            updatedAtMillis = now,
          )
        )
      "grades" ->
        dao.upsertGrade(
          LocalGradeEntity(
            id = entityId,
            schoolId = schoolId,
            studentId = j.optString("studentId"),
            studentName = j.optString("studentName"),
            classId = j.optString("classId"),
            subject = j.optString("subject"),
            teacherUid = j.optString("teacherUid"),
            score = j.optDouble("score", 0.0),
            isApproved = j.optBoolean("isApproved", false),
            reviewNote = j.optString("reviewNote"),
            version = serverVersion,
            updatedByUid = j.optString("updatedByUid"),
            syncState = SyncState.SYNCED,
            updatedAtMillis = now,
          )
        )
      "calendar_events" ->
        dao.upsertCalendarEvent(
          LocalCalendarEventEntity(
            id = entityId,
            schoolId = schoolId,
            title = j.optString("title"),
            eventType = j.optString("eventType", "ACADEMIC_EVENT"),
            dateIso = j.optString("dateIso"),
            timeSlot = j.optString("timeSlot"),
            classId = j.optString("classId", "ALL"),
            createdByUid = j.optString("createdByUid"),
            version = serverVersion,
            syncState = SyncState.SYNCED,
            updatedAtMillis = now,
          )
        )
      "finance_records" ->
        dao.upsertFinanceRecord(
          LocalFinanceEntity(
            id = entityId,
            schoolId = schoolId,
            type = j.optString("type", "INCOME"),
            amountIqd = j.optDouble("amountIqd", 0.0),
            category = j.optString("category"),
            description = j.optString("description"),
            isApproved = j.optBoolean("isApproved", false),
            approvedByUid = j.optString("approvedByUid"),
            createdByUid = j.optString("createdByUid"),
            version = serverVersion,
            syncState = SyncState.SYNCED,
            updatedAtMillis = now,
          )
        )
      "edu_materials" ->
        dao.upsertEduMaterial(
          LocalEduMaterialEntity(
            id = entityId,
            schoolId = schoolId,
            teacherUid = j.optString("teacherUid"),
            classId = j.optString("classId", "ALL"),
            subject = j.optString("subject"),
            materialType = j.optString("materialType", "LESSON_PLAN"),
            title = j.optString("title"),
            body = j.optString("body"),
            isSchoolWide = j.optBoolean("isSchoolWide", false),
            status = j.optString("status", "PUBLISHED"),
            version = serverVersion,
            updatedByUid = j.optString("updatedByUid"),
            syncState = SyncState.SYNCED,
            updatedAtMillis = now,
          )
        )
      "digital_office_docs" ->
        dao.upsertDigitalOfficeDoc(
          LocalDigitalOfficeDocEntity(
            id = entityId,
            schoolId = schoolId,
            docType = j.optString("docType", "OUTGOING"),
            category = j.optString("category", "GENERAL"),
            refNumber = j.optString("refNumber"),
            title = j.optString("title"),
            body = j.optString("body"),
            counterparty = j.optString("counterparty"),
            trackingStatus = j.optString("trackingStatus", "REGISTERED"),
            isCircular = j.optBoolean("isCircular", false),
            createdByUid = j.optString("createdByUid"),
            version = serverVersion,
            syncState = SyncState.SYNCED,
            updatedAtMillis = now,
          )
        )
    }
  }

  /**
   * Role-aligned real-time Firestore -> Room pull sync.
   * Never overwrites local rows whose syncState != SYNCED.
   */
  fun startRealtimePull(
    scope: CoroutineScope,
    schoolId: String,
    role: SchoolRole,
    uid: String,
    assignedClassIds: List<String>,
    assignedSubjects: List<String>,
  ) {
    stopRealtimePull()
    val schoolRef = firestore.collection("schools").document(schoolId)

    fun launchQuery(path: String, query: Query, onDocs: suspend (List<DocumentSnapshot>) -> Unit) {
      val job =
        scope.launch {
          query
            .snapshots()
            .catch { error ->
              val fEx =
                generateSequence(error) { it.cause }
                  .filterIsInstance<FirebaseFirestoreException>()
                  .firstOrNull()
              if (fEx == null && error is CancellationException) throw error
              if (auth.currentUser?.uid == uid) {
                handleFirestoreError(fEx ?: error, OperationType.LIST, path)
              }
            }
            .collect { snap -> onDocs(snap.documents) }
        }
      pullJobs += job
    }

    // Calendar (CAL): readable by all active members
    launchQuery("schools/$schoolId/calendar_events", schoolRef.collection("calendar_events")) { docs ->
      val localDirty =
        dao.getCalendarSnapshot(schoolId).filter { it.syncState != SyncState.SYNCED }.map { it.id }.toSet()
      val mapped = docs.mapNotNull(SyncPayloadMapper::docToCalendarEvent).filter { it.id !in localDirty }
      if (mapped.isNotEmpty()) dao.upsertCalendarEvents(mapped)
    }

    // Members (ADM / TCH)
    if (role in listOf(SchoolRole.PRINCIPAL, SchoolRole.VICE_PRINCIPAL, SchoolRole.TECH_ADMIN)) {
      launchQuery("schools/$schoolId/members", schoolRef.collection("members")) { docs ->
        val mapped = docs.mapNotNull(SyncPayloadMapper::docToMember)
        if (mapped.isNotEmpty()) dao.upsertMembers(mapped)
      }
    }

    // Classes
    when {
      role in listOf(SchoolRole.PRINCIPAL, SchoolRole.VICE_PRINCIPAL, SchoolRole.ADMIN_STAFF) ->
        launchQuery("schools/$schoolId/classes", schoolRef.collection("classes")) { docs ->
          val dirty = dao.getClassesSnapshot(schoolId).filter { it.syncState != SyncState.SYNCED }.map { it.id }.toSet()
          val mapped = docs.mapNotNull(SyncPayloadMapper::docToClass).filter { it.id !in dirty }
          if (mapped.isNotEmpty()) dao.upsertClasses(mapped)
        }
      role == SchoolRole.TEACHER && assignedClassIds.isNotEmpty() ->
        launchQuery(
          "schools/$schoolId/classes",
          schoolRef.collection("classes").whereIn("classId", assignedClassIds.take(10)),
        ) { docs ->
          val mapped = docs.mapNotNull(SyncPayloadMapper::docToClass)
          if (mapped.isNotEmpty()) dao.upsertClasses(mapped)
        }
    }

    // Students (STD) - STRICTLY EXCLUDES ACCOUNTANT
    when {
      role in listOf(SchoolRole.PRINCIPAL, SchoolRole.VICE_PRINCIPAL, SchoolRole.ADMIN_STAFF) ->
        launchQuery("schools/$schoolId/students", schoolRef.collection("students")) { docs ->
          val dirty = dao.getStudentsSnapshot(schoolId).filter { it.syncState != SyncState.SYNCED }.map { it.id }.toSet()
          val mapped = docs.mapNotNull(SyncPayloadMapper::docToStudent).filter { it.id !in dirty }
          if (mapped.isNotEmpty()) dao.upsertStudents(mapped)
        }
      role == SchoolRole.TEACHER && assignedClassIds.isNotEmpty() ->
        launchQuery(
          "schools/$schoolId/students",
          schoolRef.collection("students").whereIn("classId", assignedClassIds.take(10)),
        ) { docs ->
          val mapped = docs.mapNotNull(SyncPayloadMapper::docToStudent)
          if (mapped.isNotEmpty()) dao.upsertStudents(mapped)
        }
    }

    // Student Billing Profiles (FIN - Accountant safe projection)
    if (role in listOf(SchoolRole.PRINCIPAL, SchoolRole.VICE_PRINCIPAL, SchoolRole.ADMIN_STAFF, SchoolRole.ACCOUNTANT)) {
      launchQuery("schools/$schoolId/student_billing_profiles", schoolRef.collection("student_billing_profiles")) { docs ->
        val dirty = dao.getBillingSnapshot(schoolId).filter { it.syncState != SyncState.SYNCED }.map { it.id }.toSet()
        val mapped = docs.mapNotNull(SyncPayloadMapper::docToBilling).filter { it.id !in dirty }
        if (mapped.isNotEmpty()) dao.upsertBillingProfiles(mapped)
      }
    }

    // Attendance (ATT)
    when {
      role in listOf(SchoolRole.PRINCIPAL, SchoolRole.VICE_PRINCIPAL, SchoolRole.ADMIN_STAFF) ->
        launchQuery("schools/$schoolId/attendance", schoolRef.collection("attendance")) { docs ->
          val dirty = dao.getAttendanceSnapshot(schoolId).filter { it.syncState != SyncState.SYNCED }.map { it.id }.toSet()
          val mapped = docs.mapNotNull(SyncPayloadMapper::docToAttendance).filter { it.id !in dirty }
          if (mapped.isNotEmpty()) dao.upsertAttendances(mapped)
        }
      role == SchoolRole.TEACHER && assignedClassIds.isNotEmpty() ->
        launchQuery(
          "schools/$schoolId/attendance",
          schoolRef.collection("attendance").whereIn("classId", assignedClassIds.take(10)),
        ) { docs ->
          val dirty = dao.getAttendanceSnapshot(schoolId).filter { it.syncState != SyncState.SYNCED }.map { it.id }.toSet()
          val mapped = docs.mapNotNull(SyncPayloadMapper::docToAttendance).filter { it.id !in dirty }
          if (mapped.isNotEmpty()) dao.upsertAttendances(mapped)
        }
    }

    // Grades (GRD)
    when {
      role in listOf(SchoolRole.PRINCIPAL, SchoolRole.VICE_PRINCIPAL) ->
        launchQuery("schools/$schoolId/grades", schoolRef.collection("grades")) { docs ->
          val dirty = dao.getGradesSnapshot(schoolId).filter { it.syncState != SyncState.SYNCED }.map { it.id }.toSet()
          val mapped = docs.mapNotNull(SyncPayloadMapper::docToGrade).filter { it.id !in dirty }
          if (mapped.isNotEmpty()) dao.upsertGrades(mapped)
        }
      role == SchoolRole.TEACHER && assignedClassIds.isNotEmpty() -> {
        assignedSubjects.forEach { subj ->
          launchQuery(
            "schools/$schoolId/grades",
            schoolRef
              .collection("grades")
              .whereEqualTo("teacherUid", uid)
              .whereEqualTo("subject", subj)
              .whereIn("classId", assignedClassIds.take(10)),
          ) { docs ->
            val dirty = dao.getGradesSnapshot(schoolId).filter { it.syncState != SyncState.SYNCED }.map { it.id }.toSet()
            val mapped = docs.mapNotNull(SyncPayloadMapper::docToGrade).filter { it.id !in dirty }
            if (mapped.isNotEmpty()) dao.upsertGrades(mapped)
          }
        }
      }
    }

    // Finance (FIN)
    if (role in listOf(SchoolRole.PRINCIPAL, SchoolRole.VICE_PRINCIPAL, SchoolRole.ACCOUNTANT)) {
      launchQuery("schools/$schoolId/finance_records", schoolRef.collection("finance_records")) { docs ->
        val dirty = dao.getFinanceSnapshot(schoolId).filter { it.syncState != SyncState.SYNCED }.map { it.id }.toSet()
        val mapped = docs.mapNotNull(SyncPayloadMapper::docToFinance).filter { it.id !in dirty }
        if (mapped.isNotEmpty()) dao.upsertFinanceRecords(mapped)
      }
    }

    // Educational Materials (EDU)
    when {
      role in listOf(SchoolRole.PRINCIPAL, SchoolRole.VICE_PRINCIPAL, SchoolRole.ADMIN_STAFF) ->
        launchQuery("schools/$schoolId/edu_materials", schoolRef.collection("edu_materials")) { docs ->
          val dirty = dao.getEduSnapshot(schoolId).filter { it.syncState != SyncState.SYNCED }.map { it.id }.toSet()
          val mapped = docs.mapNotNull(SyncPayloadMapper::docToEdu).filter { it.id !in dirty }
          if (mapped.isNotEmpty()) dao.upsertEduMaterials(mapped)
        }
      role == SchoolRole.TEACHER -> {
        launchQuery(
          "schools/$schoolId/edu_materials",
          schoolRef.collection("edu_materials").whereEqualTo("isSchoolWide", true),
        ) { docs ->
          val dirty = dao.getEduSnapshot(schoolId).filter { it.syncState != SyncState.SYNCED }.map { it.id }.toSet()
          val mapped = docs.mapNotNull(SyncPayloadMapper::docToEdu).filter { it.id !in dirty }
          if (mapped.isNotEmpty()) dao.upsertEduMaterials(mapped)
        }
        if (assignedClassIds.isNotEmpty()) {
          assignedSubjects.forEach { subj ->
            launchQuery(
              "schools/$schoolId/edu_materials",
              schoolRef
                .collection("edu_materials")
                .whereEqualTo("subject", subj)
                .whereIn("classId", assignedClassIds.take(10)),
            ) { docs ->
              val dirty = dao.getEduSnapshot(schoolId).filter { it.syncState != SyncState.SYNCED }.map { it.id }.toSet()
              val mapped = docs.mapNotNull(SyncPayloadMapper::docToEdu).filter { it.id !in dirty }
              if (mapped.isNotEmpty()) dao.upsertEduMaterials(mapped)
            }
          }
        }
      }
    }

    // Digital Office Phase-1 (DSO)
    when (role) {
      SchoolRole.PRINCIPAL, SchoolRole.VICE_PRINCIPAL, SchoolRole.ADMIN_STAFF ->
        launchQuery("schools/$schoolId/digital_office_docs", schoolRef.collection("digital_office_docs")) { docs ->
          val dirty = dao.getDigitalOfficeSnapshot(schoolId).filter { it.syncState != SyncState.SYNCED }.map { it.id }.toSet()
          val mapped = docs.mapNotNull(SyncPayloadMapper::docToDso).filter { it.id !in dirty }
          if (mapped.isNotEmpty()) dao.upsertDigitalOfficeDocs(mapped)
        }
      SchoolRole.ACCOUNTANT ->
        launchQuery(
          "schools/$schoolId/digital_office_docs",
          schoolRef.collection("digital_office_docs").whereEqualTo("category", "FINANCE"),
        ) { docs ->
          val mapped = docs.mapNotNull(SyncPayloadMapper::docToDso)
          if (mapped.isNotEmpty()) dao.upsertDigitalOfficeDocs(mapped)
        }
      SchoolRole.TEACHER ->
        launchQuery(
          "schools/$schoolId/digital_office_docs",
          schoolRef.collection("digital_office_docs").whereEqualTo("isCircular", true),
        ) { docs ->
          val mapped = docs.mapNotNull(SyncPayloadMapper::docToDso)
          if (mapped.isNotEmpty()) dao.upsertDigitalOfficeDocs(mapped)
        }
      SchoolRole.TECH_ADMIN -> Unit
    }

    // Audit Logs (ANA)
    val auditQuery: Query? =
      when (role) {
        SchoolRole.PRINCIPAL, SchoolRole.VICE_PRINCIPAL -> schoolRef.collection("audit_logs")
        SchoolRole.ACCOUNTANT ->
          schoolRef
            .collection("audit_logs")
            .whereIn("targetCollection", listOf("finance_records", "student_billing_profiles"))
        SchoolRole.ADMIN_STAFF ->
          schoolRef
            .collection("audit_logs")
            .whereIn(
              "targetCollection",
              listOf("students", "classes", "digital_office_docs", "student_billing_profiles", "settings", "calendar_events"),
            )
        SchoolRole.TEACHER -> schoolRef.collection("audit_logs").whereEqualTo("actorUid", uid)
        SchoolRole.TECH_ADMIN -> null
      }
    if (auditQuery != null) {
      launchQuery("schools/$schoolId/audit_logs", auditQuery) { docs ->
        val mapped = docs.mapNotNull(SyncPayloadMapper::docToAudit)
        if (mapped.isNotEmpty()) dao.upsertAuditLogs(mapped)
      }
    }
  }

  fun stopRealtimePull() {
    pullJobs.forEach { it.cancel() }
    pullJobs.clear()
  }
}
