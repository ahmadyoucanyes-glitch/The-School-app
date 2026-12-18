package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.core.firebase.FirebaseProvider
import com.example.core.network.NetworkMonitor
import com.example.data.local.SchoolLocalDatabase
import com.example.data.repository.Phase1TenantRepository
import com.example.data.repository.SchoolRepository
import com.example.data.sync.SyncEngine
import com.example.ui.auth.AuthScreen
import com.example.ui.school.AppShellScreen
import com.example.ui.school.SchoolViewModel
import com.example.ui.theme.MyApplicationTheme
import com.google.firebase.auth.FirebaseAuth

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    setContent {
      MyApplicationTheme {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
          AppContent()
        }
      }
    }
  }
}

@Composable
fun AppContent() {
  val auth = remember { FirebaseProvider.auth() }
  var currentUser by remember { mutableStateOf(auth.currentUser) }

  DisposableEffect(Unit) {
    val listener = FirebaseAuth.AuthStateListener { firebaseAuth -> currentUser = firebaseAuth.currentUser }
    auth.addAuthStateListener(listener)
    onDispose { auth.removeAuthStateListener(listener) }
  }

  if (currentUser == null) {
    AuthScreen(onAuthSuccess = { currentUser = auth.currentUser })
  } else {
    val uid = currentUser!!.uid
    val context = LocalContext.current
    key(uid) {
      val appViewModel: SchoolViewModel =
        viewModel(
          key = uid,
          factory =
            viewModelFactory {
              initializer {
                val appContext = context.applicationContext
                val db = FirebaseProvider.firestore(appContext)
                val localDb = SchoolLocalDatabase.getInstance(appContext)
                val syncEngine = SyncEngine(localDb = localDb, firestore = db, auth = auth)
                val tenantRepo = Phase1TenantRepository(db = db, auth = auth)
                val schoolRepo =
                  SchoolRepository(
                    localDb = localDb,
                    firestore = db,
                    auth = auth,
                    syncEngine = syncEngine,
                  )
                val networkMonitor = NetworkMonitor(appContext)
                SchoolViewModel(
                  uid = uid,
                  tenantRepo = tenantRepo,
                  schoolRepo = schoolRepo,
                  syncEngine = syncEngine,
                  networkMonitor = networkMonitor,
                )
              }
            },
        )
      AppShellScreen(
        viewModel = appViewModel,
        onSignedOut = { currentUser = null },
      )
    }
  }
}
