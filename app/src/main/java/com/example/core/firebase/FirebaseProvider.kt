package com.example.core.firebase

import android.content.Context
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

object FirebaseProvider {
  @Volatile private var firestoreInstance: FirebaseFirestore? = null

  fun databaseId(context: Context): String {
    return context.applicationContext.getString(R.string.firestore_database_id)
  }

  fun firestore(context: Context): FirebaseFirestore {
    return firestoreInstance
      ?: synchronized(this) {
        firestoreInstance
          ?: FirebaseFirestore.getInstance(databaseId(context)).also {
            firestoreInstance = it
          }
      }
  }

  fun auth(): FirebaseAuth = Firebase.auth
}
