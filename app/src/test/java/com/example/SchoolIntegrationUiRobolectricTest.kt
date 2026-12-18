package com.example

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.LayoutDirection
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.network.NetworkMonitor
import com.example.data.local.LocalAuditLogEntity
import com.example.data.local.LocalDigitalOfficeDocEntity
import com.example.data.local.LocalFinanceEntity
import com.example.data.local.LocalStudentEntity
import com.example.data.local.OutboxStatus
import com.example.data.local.SchoolLocalDatabase
import com.example.data.local.SyncConflictEntity
import com.example.data.local.SyncOutboxEntity
import com.example.data.local.SyncState
import com.example.data.model.GlobalMembership
import com.example.data.model.SchoolMember
import com.example.data.model.SchoolRole
import com.example.data.model.SchoolTenant
import com.example.data.repository.Phase1TenantRepository
import com.example.data.repository.SchoolRepository
import com.example.data.sync.SyncEngine
import com.example.ui.auth.AuthScreen
import com.example.ui.school.AnalyticsAndSyncModuleScreen
import com.example.ui.school.ConnectivityStatusStrip
import com.example.ui.school.DigitalOfficeModuleScreen
import com.example.ui.school.SchoolRoomBundle
import com.example.ui.school.SchoolViewModel
import com.example.ui.school.TenantSessionState
import com.example.ui.theme.MyApplicationTheme
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SchoolIntegrationUiRobolectricTest {

  @get:Rule val composeTestRule = createComposeRule()

  private lateinit var context: Context
  private lateinit var localDb: SchoolLocalDatabase
  private lateinit var syncEngine: SyncEngine
  private lateinit var viewModel: SchoolViewModel

  private val sampleSession =
    TenantSessionState.Assigned(
      membership = GlobalMembership(id = "u1", uid = "u1", schoolId = "school_alpha", role = "PRINCIPAL", active = true),
      school = SchoolTenant(id = "school_alpha", schoolId = "school_alpha", name = "ثانوية الرصافة", governorate = "بغداد", academicYear = "2025-2026"),
      member = SchoolMember(id = "u1", uid = "u1", schoolId = "school_alpha", role = "PRINCIPAL", active = true),
    )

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
    val firestore = FirebaseFirestore.getInstance(context.getString(R.string.firestore_database_id))
    syncEngine = SyncEngine(localDb = localDb, firestore = firestore, auth = auth)
    val tenantRepo = Phase1TenantRepository(firestore, auth)
    val schoolRepo = SchoolRepository(localDb, firestore, auth, syncEngine)
    val networkMonitor = NetworkMonitor(context)
    viewModel = SchoolViewModel("u1", tenantRepo, schoolRepo, syncEngine, networkMonitor)
  }

  @After
  fun tearDown() {
    localDb.close()
  }

  @Test
  fun auth_screen_displays_arabic_rtl_and_google_sign_in_button() {
    composeTestRule.setContent {
      MyApplicationTheme {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
          AuthScreen(onAuthSuccess = {})
        }
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("منصة المدرسة العراقية").assertIsDisplayed()
    composeTestRule.onNodeWithTag("google_sign_in_button").assertIsDisplayed().assertHasClickAction()
  }

  @Test
  fun digital_office_screen_renders_tabs_documents_and_pdf_export_button() {
    val docs =
      listOf(
        LocalDigitalOfficeDocEntity("dso_out", "school_alpha", "OUTGOING", "GENERAL", "12/2026", "كتاب صادر تجريبي", "نص الكتاب", "التربية", "DISPATCHED", false, "u1", 1L, SyncState.SYNCED, 1000L),
        LocalDigitalOfficeDocEntity("dso_in", "school_alpha", "INCOMING", "GENERAL", "99/2026", "كتاب وارد تجريبي", "وارد المديرية", "المديرية", "RECEIVED", true, "u1", 1L, SyncState.PENDING_CREATE, 2000L),
        LocalDigitalOfficeDocEntity("dso_tpl", "school_alpha", "TEMPLATE", "GENERAL", "TPL-1", "قالب تأييد استمرارية", "نموذج قالب", "داخلي", "REGISTERED", false, "u1", 1L, SyncState.SYNCED, 3000L),
      )

    composeTestRule.setContent {
      MyApplicationTheme {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
          DigitalOfficeModuleScreen(
            session = sampleSession,
            roomBundle = SchoolRoomBundle(dsoDocs = docs),
            viewModel = viewModel,
          )
        }
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("كتاب صادر تجريبي").assertIsDisplayed()
    composeTestRule.onNodeWithTag("dso_export_pdf_dso_out").performScrollTo().assertIsDisplayed().assertHasClickAction()

    composeTestRule.onNodeWithText("قوالب").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("قالب تأييد استمرارية").performScrollTo().assertIsDisplayed()
  }

  @Test
  fun analytics_conflict_center_renders_open_conflict_and_resolves_accept_server_into_room() {
    val dao = localDb.schoolDataDao()
    val queueDao = localDb.syncQueueDao()

    val conflict =
      SyncConflictEntity(
        conflictId = "conf_ui_1",
        schoolId = "school_alpha",
        outboxId = "out_ui",
        entityCollection = "students",
        entityId = "stu_ui",
        localExpectedVersion = 1L,
        serverVersion = 2L,
        localPayloadJson = """{"fullName":"اسم محلي","classId":"c1","status":"ACTIVE"}""",
        serverPayloadJson = """{"fullName":"اسم الخادم المعتمد","classId":"c1","status":"ACTIVE"}""",
        summary = "تعديل طالب",
        resolved = false,
        resolutionChoice = null,
        createdAtMillis = 10L,
      )

    val student =
      runBlocking {
        dao.upsertStudent(LocalStudentEntity("stu_ui", "school_alpha", "c1", "اسم محلي", "ACTIVE", 1L, "u1", SyncState.CONFLICT, 10L))
        queueDao.upsertOutbox(
          SyncOutboxEntity("out_ui", "school_alpha", "u1", SchoolRole.PRINCIPAL.name, "مدير", "students", "stu_ui", "UPDATE", 1L, """{"fullName":"اسم محلي","classId":"c1","status":"ACTIVE"}""", "aud_ui", "تعديل", OutboxStatus.CONFLICT, 0, 0L, "تعارض", 10L, 10L)
        )
        queueDao.upsertConflict(conflict)
        dao.getStudentById("stu_ui")!!
      }

    val bundle =
      SchoolRoomBundle(
        students = listOf(student),
        financeRecords = listOf(LocalFinanceEntity("f1", "school_alpha", "INCOME", 500000.0, "أقساط", "دفع", true, "u1", "u1", 1L, SyncState.SYNCED, 10L)),
        conflicts = listOf(conflict),
        auditLogs = listOf(LocalAuditLogEntity("a1", "school_alpha", "u1", "مدير", "PRINCIPAL", "CONFLICT_DETECTED", "students", "stu_ui", "CONFLICT", "تعارض إصدار", 10L, true)),
      )

    composeTestRule.setContent {
      MyApplicationTheme {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
          AnalyticsAndSyncModuleScreen(session = sampleSession, roomBundle = bundle, viewModel = viewModel)
        }
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("conflict_keep_local_conf_ui_1").performScrollTo().assertIsDisplayed().assertHasClickAction()
    composeTestRule.onNodeWithTag("conflict_accept_server_conf_ui_1").performScrollTo().assertIsDisplayed().performClick()

    composeTestRule.waitUntil(timeoutMillis = 5000L) {
      org.robolectric.shadows.ShadowLooper.idleMainLooper()
      Thread.sleep(20)
      runBlocking { queueDao.getConflictById("conf_ui_1")?.resolved == true }
    }
    val resolvedStu = runBlocking { dao.getStudentById("stu_ui")!! }
    assertEquals(SyncState.SYNCED, resolvedStu.syncState)
    assertEquals("اسم الخادم المعتمد", resolvedStu.fullName)
    assertTrue(runBlocking { queueDao.observeOpenConflicts("school_alpha").first().isEmpty() })
  }

  @Test
  fun connectivity_strip_displays_offline_pending_and_conflict_counts() {
    composeTestRule.setContent {
      MyApplicationTheme {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
          ConnectivityStatusStrip(
            isOnline = false,
            pendingCount = 3,
            failedCount = 0,
            conflictCount = 1,
            isSyncing = false,
            onSyncNow = {},
            onOpenConflicts = {},
          )
        }
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("غير متصل — العمل محفوظ محلياً في Room").assertIsDisplayed()
    composeTestRule.onNodeWithTag("resolve_conflicts_chip_button").assertIsDisplayed().assertHasClickAction()
    composeTestRule.onNodeWithTag("manual_sync_button").assertIsDisplayed().assertHasClickAction()
  }
}
