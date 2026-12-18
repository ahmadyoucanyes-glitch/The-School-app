package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.pdf.DigitalOfficePdfGenerator
import com.example.core.rbac.SchoolPermissionPolicy
import com.example.core.rbac.SchoolSection
import com.example.data.local.LocalDigitalOfficeDocEntity
import com.example.data.local.LocalStudentEntity
import com.example.data.local.OutboxStatus
import com.example.data.local.SchoolLocalDatabase
import com.example.data.local.SyncConflictEntity
import com.example.data.local.SyncOutboxEntity
import com.example.data.local.SyncState
import com.example.data.model.SchoolRole
import com.example.data.sync.SyncEngine
import com.example.data.sync.SyncPayloadMapper
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SchoolPlatformRobolectricTest {

  private lateinit var context: Context
  private lateinit var localDb: SchoolLocalDatabase
  private lateinit var syncEngine: SyncEngine

  @Before
  fun setUp() {
    context = ApplicationProvider.getApplicationContext()
    localDb =
      Room.inMemoryDatabaseBuilder(context, SchoolLocalDatabase::class.java)
        .allowMainThreadQueries()
        .build()

    if (FirebaseApp.getApps(context).isEmpty()) {
      FirebaseApp.initializeApp(
        context,
        FirebaseOptions.Builder()
          .setApplicationId("1:123456:android:abcdef")
          .setApiKey("AIzaSyDummyTestKeyForRobolectric0000")
          .setProjectId("test-school-project")
          .build(),
      )
    }
    val auth = FirebaseAuth.getInstance()
    val dbId = context.getString(R.string.firestore_database_id)
    val firestore = FirebaseFirestore.getInstance(dbId)
    syncEngine = SyncEngine(localDb = localDb, firestore = firestore, auth = auth)
  }

  @After
  fun tearDown() {
    localDb.close()
  }

  @Test
  fun offline_mutation_queues_outbox_and_keeps_pending_state_before_server_ack() = runBlocking {
    val schoolId = "school_alpha"
    val payload = """{"fullName":"علي حسن","classId":"grade6_a","status":"ACTIVE"}"""

    syncEngine.enqueueMutation(
      schoolId = schoolId,
      actorUid = "uid_principal_1",
      actorName = "مدير المدرسة",
      actorRole = SchoolRole.PRINCIPAL,
      collection = "students",
      entityId = "stu_001",
      operation = "CREATE",
      expectedVersion = 0L,
      payloadJson = payload,
      auditSummary = "تسجيل طالب جديد: علي حسن",
    ) {
      localDb.schoolDataDao().upsertStudent(
        LocalStudentEntity(
          id = "stu_001",
          schoolId = schoolId,
          classId = "grade6_a",
          fullName = "علي حسن",
          status = "ACTIVE",
          version = 1L,
          updatedByUid = "uid_principal_1",
          syncState = SyncState.PENDING_CREATE,
          updatedAtMillis = 1000L,
        )
      )
    }

    val student = localDb.schoolDataDao().getStudentById("stu_001")
    assertNotNull(student)
    assertEquals(SyncState.PENDING_CREATE, student!!.syncState)

    val outbox = localDb.syncQueueDao().observeActiveOutbox(schoolId).first()
    assertEquals(1, outbox.size)
    assertEquals(OutboxStatus.PENDING, outbox.first().status)

    val audits = localDb.schoolDataDao().observeAuditLogs(schoolId).first()
    assertEquals(1, audits.size)
    assertFalse("Local audit log must not be marked server-confirmed before sync", audits.first().isServerConfirmed)
  }

  @Test
  fun conflict_resolution_accept_server_and_keep_local_preserve_integrity() = runBlocking {
    val dao = localDb.schoolDataDao()
    val queueDao = localDb.syncQueueDao()
    val schoolId = "school_alpha"

    dao.upsertStudent(
      LocalStudentEntity(
        id = "stu_c1",
        schoolId = schoolId,
        classId = "grade6_a",
        fullName = "الاسم المحلي المعدّل",
        status = "ACTIVE",
        version = 1L,
        updatedByUid = "uid_1",
        syncState = SyncState.CONFLICT,
        updatedAtMillis = 2000L,
      )
    )
    queueDao.upsertOutbox(
      SyncOutboxEntity(
        outboxId = "out_c1",
        schoolId = schoolId,
        actorUid = "uid_1",
        actorRole = SchoolRole.ADMIN_STAFF.name,
        actorName = "موظف",
        entityCollection = "students",
        entityId = "stu_c1",
        operation = "UPDATE",
        expectedVersion = 1L,
        payloadJson = """{"fullName":"الاسم المحلي المعدّل","classId":"grade6_a","status":"ACTIVE"}""",
        auditId = "aud_c1",
        auditSummary = "تحديث",
        status = OutboxStatus.CONFLICT,
        retryCount = 0,
        nextRetryAtMillis = 0L,
        lastError = "تعارض",
        createdAtMillis = 1000L,
        updatedAtMillis = 2000L,
      )
    )
    queueDao.upsertConflict(
      SyncConflictEntity(
        conflictId = "conf_1",
        schoolId = schoolId,
        outboxId = "out_c1",
        entityCollection = "students",
        entityId = "stu_c1",
        localExpectedVersion = 1L,
        serverVersion = 2L,
        localPayloadJson = """{"fullName":"الاسم المحلي المعدّل","classId":"grade6_a","status":"ACTIVE"}""",
        serverPayloadJson = """{"fullName":"اسم الخادم المعتمد","classId":"grade6_b","status":"ACTIVE"}""",
        summary = "تعارض طالب",
        resolved = false,
        resolutionChoice = null,
        createdAtMillis = 2000L,
      )
    )

    // Case A: KEEP_LOCAL -> re-queues with expectedVersion = serverVersion (2L)
    val keepRes = syncEngine.resolveConflict("conf_1", keepLocal = true, isOnline = false)
    assertTrue(keepRes.isSuccess)
    val updatedOutbox = queueDao.getOutboxById("out_c1")!!
    assertEquals(OutboxStatus.PENDING, updatedOutbox.status)
    assertEquals("RESOLVE_CONFLICT", updatedOutbox.operation)
    assertEquals(2L, updatedOutbox.expectedVersion)

    // Case B: ACCEPT_SERVER on second conflict -> applies server snapshot & marks SYNCED v3
    queueDao.upsertConflict(
      SyncConflictEntity(
        conflictId = "conf_2",
        schoolId = schoolId,
        outboxId = "out_c1",
        entityCollection = "students",
        entityId = "stu_c1",
        localExpectedVersion = 2L,
        serverVersion = 3L,
        localPayloadJson = """{"fullName":"محلي","classId":"grade6_a","status":"ACTIVE"}""",
        serverPayloadJson = """{"fullName":"النسخة النهائية من الخادم","classId":"grade6_b","status":"ACTIVE"}""",
        summary = "تعارض",
        resolved = false,
        resolutionChoice = null,
        createdAtMillis = 3000L,
      )
    )
    val acceptRes = syncEngine.resolveConflict("conf_2", keepLocal = false, isOnline = false)
    assertTrue(acceptRes.isSuccess)
    val finalStu = dao.getStudentById("stu_c1")!!
    assertEquals(SyncState.SYNCED, finalStu.syncState)
    assertEquals(3L, finalStu.version)
    assertEquals("النسخة النهائية من الخادم", finalStu.fullName)
    assertEquals("grade6_b", finalStu.classId)
  }

  @Test
  fun tenant_isolation_and_purge_prevent_cross_school_data_leakage() = runBlocking {
    val dao = localDb.schoolDataDao()
    dao.upsertStudent(LocalStudentEntity("s_a", "school_alpha", "c1", "طالب أ", "ACTIVE", 1L, "u1", SyncState.SYNCED, 10L))
    dao.upsertStudent(LocalStudentEntity("s_b", "school_beta", "c2", "طالب ب", "ACTIVE", 1L, "u2", SyncState.SYNCED, 10L))

    val alphaList = dao.observeStudents("school_alpha").first()
    assertEquals(listOf("s_a"), alphaList.map { it.id })

    syncEngine.purgeOtherSchools("school_alpha")
    val betaAfterPurge = dao.observeStudents("school_beta").first()
    assertTrue("Cross-school records must be wiped upon school switch", betaAfterPurge.isEmpty())
  }

  @Test
  fun recover_in_flight_resets_interrupted_outbox_items_to_pending() = runBlocking {
    val queueDao = localDb.syncQueueDao()
    queueDao.upsertOutbox(
      SyncOutboxEntity(
        outboxId = "out_crash",
        schoolId = "school_alpha",
        actorUid = "u1",
        actorRole = SchoolRole.PRINCIPAL.name,
        actorName = "u1",
        entityCollection = "students",
        entityId = "s1",
        operation = "CREATE",
        expectedVersion = 0L,
        payloadJson = "{}",
        auditId = "aud_1",
        auditSummary = "test",
        status = OutboxStatus.IN_FLIGHT,
        retryCount = 0,
        nextRetryAtMillis = 0L,
        lastError = null,
        createdAtMillis = 10L,
        updatedAtMillis = 10L,
      )
    )
    queueDao.recoverInFlight("school_alpha")
    val ready = queueDao.getReadyBatch("school_alpha", nowMillis = 9999999L, limit = 5)
    assertEquals(1, ready.size)
    assertEquals(OutboxStatus.PENDING, ready.first().status)
  }

  @Test
  fun rbac_policy_matches_six_roles_and_excludes_parent_and_student_pii_for_accountant() {
    assertEquals(6, SchoolRole.entries.size)
    assertFalse(SchoolRole.entries.any { it.name.contains("PARENT", ignoreCase = true) })

    val accountantSections = SchoolPermissionPolicy.visibleSections(SchoolRole.ACCOUNTANT)
    assertFalse(SchoolSection.STD in accountantSections)
    assertFalse(SchoolSection.ATT in accountantSections)
    assertFalse(SchoolSection.GRD in accountantSections)
    assertTrue(SchoolSection.FIN in accountantSections)
    assertTrue(SchoolSection.DSO in accountantSections)
    assertFalse(SchoolPermissionPolicy.canWriteStudents(SchoolRole.ACCOUNTANT))

    assertTrue(SchoolPermissionPolicy.canApproveGrades(SchoolRole.PRINCIPAL))
    assertFalse(SchoolPermissionPolicy.canApproveGrades(SchoolRole.TEACHER))
    assertFalse(SchoolPermissionPolicy.canCreateFinance(SchoolRole.TEACHER))
  }

  @Test
  fun digital_office_file_provider_and_share_intent_work_with_manifest_config() {
    val pdfDir = java.io.File(context.filesDir, "pdfs").apply { mkdirs() }
    val testPdf = java.io.File(pdfDir, "dso_sample_v1.pdf").apply {
      writeBytes("%PDF-1.4\n%%EOF\n".toByteArray())
    }
    val uri =
      androidx.core.content.FileProvider.getUriForFile(
        context,
        "${context.packageName}.fileprovider",
        testPdf,
      )
    assertEquals("content", uri.scheme)

    val shareIntent = DigitalOfficePdfGenerator.buildShareIntent(uri, "كتاب رسمي تجريبي")
    assertEquals(android.content.Intent.ACTION_SEND, shareIntent.action)
    assertEquals("application/pdf", shareIntent.type)
    assertTrue(
      (shareIntent.flags and android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0
    )
    assertEquals("كتاب رسمي تجريبي", shareIntent.getStringExtra(android.content.Intent.EXTRA_SUBJECT))
  }

  @Test
  fun sync_payload_mapper_injects_school_id_and_version_correctly() {
    val map =
      SyncPayloadMapper.buildFirestoreWriteMap(
        collection = "finance_records",
        schoolId = "school_alpha",
        entityId = "fin_1",
        actorUid = "uid_acc",
        operation = "CREATE",
        targetVersion = 1L,
        auditId = "aud_fin_1",
        payloadJson = """{"type":"INCOME","amountIqd":500000,"category":"أقساط","description":"قسط"}""",
      )
    assertEquals("school_alpha", map["schoolId"])
    assertEquals(1L, map["version"])
    assertEquals("aud_fin_1", map["lastAuditId"])
    assertEquals(false, map["isApproved"])
  }

  @Test
  fun sequential_offline_updates_on_same_entity_increment_expected_versions_without_self_conflict() = runBlocking {
    val schoolId = "school_alpha"
    val dao = localDb.schoolDataDao()
    val queueDao = localDb.syncQueueDao()

    // 1. Offline CREATE stu_seq (version=1 locally, outbox expectedVersion=0)
    syncEngine.enqueueMutation(
      schoolId = schoolId,
      actorUid = "u1",
      actorName = "مدير",
      actorRole = SchoolRole.PRINCIPAL,
      collection = "students",
      entityId = "stu_seq",
      operation = "CREATE",
      expectedVersion = 0L,
      payloadJson = """{"fullName":"زينة كريم","classId":"grade6_a","status":"ACTIVE"}""",
      auditSummary = "إنشاء طالب",
    ) {
      dao.upsertStudent(LocalStudentEntity("stu_seq", schoolId, "grade6_a", "زينة كريم", "ACTIVE", 1L, "u1", SyncState.PENDING_CREATE, 100L))
    }

    // 2. First offline UPDATE on stu_seq -> priorUpdates(UPDATE) == 0, expectedVersion == 1
    syncEngine.enqueueMutation(
      schoolId = schoolId,
      actorUid = "u1",
      actorName = "مدير",
      actorRole = SchoolRole.PRINCIPAL,
      collection = "students",
      entityId = "stu_seq",
      operation = "UPDATE",
      expectedVersion = 1L,
      payloadJson = """{"fullName":"زينة كريم علي","classId":"grade6_a","status":"ACTIVE"}""",
      auditSummary = "تعديل 1",
    ) {
      dao.upsertStudent(LocalStudentEntity("stu_seq", schoolId, "grade6_a", "زينة كريم علي", "ACTIVE", 1L, "u1", SyncState.PENDING_UPDATE, 200L))
    }

    // 3. Second offline UPDATE on stu_seq while first is still PENDING -> expectedVersion == 1 + 1 == 2
    syncEngine.enqueueMutation(
      schoolId = schoolId,
      actorUid = "u1",
      actorName = "مدير",
      actorRole = SchoolRole.PRINCIPAL,
      collection = "students",
      entityId = "stu_seq",
      operation = "UPDATE",
      expectedVersion = 1L,
      payloadJson = """{"fullName":"زينة كريم علي حسون","classId":"grade6_b","status":"ACTIVE"}""",
      auditSummary = "تعديل 2",
    ) {
      dao.upsertStudent(LocalStudentEntity("stu_seq", schoolId, "grade6_b", "زينة كريم علي حسون", "ACTIVE", 1L, "u1", SyncState.PENDING_UPDATE, 300L))
    }

    val outbox = queueDao.observeActiveOutbox(schoolId).first()
    assertEquals(3, outbox.size)
    assertEquals(listOf(0L, 1L, 2L), outbox.map { it.expectedVersion })
    assertEquals(listOf("CREATE", "UPDATE", "UPDATE"), outbox.map { it.operation })
  }

  @Test
  fun offline_multi_module_student_finance_dso_persist_and_purge_all_clears_outbox_and_conflicts() = runBlocking {
    val schoolId = "school_alpha"
    val dao = localDb.schoolDataDao()
    val queueDao = localDb.syncQueueDao()

    syncEngine.enqueueMutation(
      schoolId, "u1", "مستخدم", SchoolRole.PRINCIPAL, "students", "stu_m1", "CREATE", 0L,
      """{"fullName":"سجاد","classId":"c1","status":"ACTIVE"}""", "طالب",
    ) {
      dao.upsertStudent(LocalStudentEntity("stu_m1", schoolId, "c1", "سجاد", "ACTIVE", 1L, "u1", SyncState.PENDING_CREATE, 10L))
    }
    syncEngine.enqueueMutation(
      schoolId, "u2", "محاسب", SchoolRole.ACCOUNTANT, "finance_records", "fin_m1", "CREATE", 0L,
      """{"type":"INCOME","amountIqd":150000,"category":"رسوم","description":"قسط"}""", "مالية",
    ) {
      dao.upsertFinanceRecord(com.example.data.local.LocalFinanceEntity("fin_m1", schoolId, "INCOME", 150000.0, "رسوم", "قسط", false, "", "u2", 1L, SyncState.PENDING_CREATE, 20L))
    }
    syncEngine.enqueueMutation(
      schoolId, "u3", "إداري", SchoolRole.ADMIN_STAFF, "digital_office_docs", "dso_m1", "CREATE", 0L,
      """{"docType":"OUTGOING","category":"GENERAL","refNumber":"10","title":"كتاب","body":"نص","counterparty":"المديرية","trackingStatus":"REGISTERED","isCircular":false}""", "مكتب",
    ) {
      dao.upsertDigitalOfficeDoc(LocalDigitalOfficeDocEntity("dso_m1", schoolId, "OUTGOING", "GENERAL", "10", "كتاب", "نص", "المديرية", "REGISTERED", false, "u3", 1L, SyncState.PENDING_CREATE, 30L))
    }

    assertEquals(3, queueDao.observeActiveOutbox(schoolId).first().size)

    // Switch to an unassigned account -> purgeAllLocalData must wipe everything including outbox
    syncEngine.purgeAllLocalData()
    assertTrue(dao.observeStudents(schoolId).first().isEmpty())
    assertTrue(dao.observeFinanceRecords(schoolId).first().isEmpty())
    assertTrue(dao.observeDigitalOfficeDocs(schoolId).first().isEmpty())
    assertTrue(queueDao.observeActiveOutbox(schoolId).first().isEmpty())
  }
}
