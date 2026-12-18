package com.example.data.repository

import com.example.core.firebase.OperationType
import com.example.core.firebase.handleFirestoreError
import com.example.data.model.GlobalMembership
import com.example.data.model.SchoolMember
import com.example.data.model.SchoolRole
import com.example.data.model.SchoolTenant
import com.example.data.model.StudentRecord
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.snapshots
import java.util.Date
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

sealed interface MembershipLookupResult {
  data object Unassigned : MembershipLookupResult

  data class Assigned(
    val membership: GlobalMembership,
    val school: SchoolTenant?,
    val member: SchoolMember?,
  ) : MembershipLookupResult
}

sealed interface IsolationProbeOutcome {
  data class DeniedByRules(val detail: String) : IsolationProbeOutcome

  data class UnexpectedlyAllowed(val count: Int) : IsolationProbeOutcome
}

class Phase1TenantRepository(
  private val db: FirebaseFirestore,
  private val auth: FirebaseAuth,
) {
  private val validIdRegex = Regex("^[a-zA-Z0-9_\\-]+$")

  private fun requireUserId(): String {
    return auth.currentUser?.uid
      ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
  }

  private fun requireUserEmail(): String {
    return auth.currentUser?.email?.trim()?.lowercase()
      ?: throw IllegalStateException("Verified Google email is required.")
  }

  private fun validateId(id: String, label: String) {
    require(id.length in 3..128 && validIdRegex.matches(id)) {
      "$label must be 3-128 chars using letters, numbers, '_' or '-'."
    }
  }

  suspend fun loadCurrentMembership(): Result<MembershipLookupResult> {
    val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
    val pointerPath = "school_memberships/$uid"
    return try {
      val source =
        try {
          val testSnap = db.document(pointerPath).get(Source.SERVER).await()
          return resolveMembershipSnapshots(uid, testSnap, Source.SERVER)
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          val fEx =
            generateSequence<Throwable>(e) { it.cause }
              .filterIsInstance<FirebaseFirestoreException>()
              .firstOrNull()
          if (fEx?.code == FirebaseFirestoreException.Code.UNAVAILABLE) {
            Source.CACHE
          } else {
            throw e
          }
        }
      val cachedPointer = db.document(pointerPath).get(source).await()
      resolveMembershipSnapshots(uid, cachedPointer, source)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.GET, pointerPath)
      Result.failure(e)
    }
  }

  private suspend fun resolveMembershipSnapshots(
    uid: String,
    pointerSnap: DocumentSnapshot,
    source: Source,
  ): Result<MembershipLookupResult> {
    if (!pointerSnap.exists()) {
      return Result.success(MembershipLookupResult.Unassigned)
    }
    val membership =
      pointerSnap.toObject(
        GlobalMembership::class.java,
        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
      ) ?: return Result.success(MembershipLookupResult.Unassigned)

    val schoolSnap =
      db.collection("schools").document(membership.schoolId).get(source).await()
    val memberSnap =
      db.collection("schools")
        .document(membership.schoolId)
        .collection("members")
        .document(uid)
        .get(source)
        .await()

    return Result.success(
      MembershipLookupResult.Assigned(
        membership = membership,
        school =
          schoolSnap.toObject(
            SchoolTenant::class.java,
            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
          ),
        member =
          memberSnap.toObject(
            SchoolMember::class.java,
            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
          ),
      )
    )
  }

  suspend fun createSchoolAtomic(
    schoolId: String,
    schoolName: String,
    governorate: String,
    academicYear: String,
  ): Result<Unit> {
    val cleanId = schoolId.trim()
    val cleanName = schoolName.trim()
    val cleanGov = governorate.trim()
    val cleanYear = academicYear.trim()
    val path = "schools/$cleanId"
    return try {
      val uid = requireUserId()
      val email = requireUserEmail()
      val displayName = auth.currentUser?.displayName?.takeIf { it.isNotBlank() } ?: email
      validateId(cleanId, "School ID")
      require(cleanName.length in 3..100) { "School name must be 3-100 characters." }
      require(cleanGov.length in 2..50) { "Governorate must be 2-50 characters." }
      require(cleanYear.length in 4..20) { "Academic year must be 4-20 characters." }

      val batch = db.batch()
      val schoolRef = db.collection("schools").document(cleanId)
      val memberRef = schoolRef.collection("members").document(uid)
      val globalRef = db.collection("school_memberships").document(uid)

      batch.set(
        schoolRef,
        mapOf(
          "schoolId" to cleanId,
          "name" to cleanName,
          "governorate" to cleanGov,
          "academicYear" to cleanYear,
          "createdByUid" to uid,
          "activePrincipalCount" to 1L,
          "version" to 1L,
          "createdAt" to FieldValue.serverTimestamp(),
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      )

      batch.set(
        memberRef,
        mapOf(
          "uid" to uid,
          "schoolId" to cleanId,
          "role" to SchoolRole.PRINCIPAL.name,
          "isActive" to true,
          "assignedClassIds" to emptyList<String>(),
          "assignedSubjects" to emptyList<String>(),
          "version" to 1L,
          "joinedAt" to FieldValue.serverTimestamp(),
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      )

      batch.set(
        globalRef,
        mapOf(
          "uid" to uid,
          "schoolId" to cleanId,
          "role" to SchoolRole.PRINCIPAL.name,
          "isActive" to true,
          "email" to email,
          "displayName" to displayName,
          "version" to 1L,
          "joinedAt" to FieldValue.serverTimestamp(),
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      )

      batch.commit().await()

      // Initialize empty academic_catalog + audit log in follow-up batch once Principal exists
      val catAuditId = "aud_cat_${UUID.randomUUID().toString().replace("-", "").take(12)}"
      val catBatch = db.batch()
      catBatch.set(
        schoolRef.collection("settings").document("academic_catalog"),
        mapOf(
          "schoolId" to cleanId,
          "classMap" to emptyMap<String, Boolean>(),
          "subjectMap" to emptyMap<String, Boolean>(),
          "version" to 1L,
          "updatedByUid" to uid,
          "lastAuditId" to catAuditId,
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      )
      catBatch.set(
        schoolRef.collection("audit_logs").document(catAuditId),
        mapOf(
          "schoolId" to cleanId,
          "actorUid" to uid,
          "actorName" to displayName,
          "actorRole" to SchoolRole.PRINCIPAL.name,
          "actionType" to "CREATE",
          "targetCollection" to "settings",
          "targetId" to "academic_catalog",
          "outcome" to "SUCCESS",
          "summary" to "Initialized academic catalog for $cleanId",
          "timestamp" to FieldValue.serverTimestamp(),
        ),
      )
      catBatch.commit().await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.CREATE, path)
      Result.failure(e)
    }
  }

  suspend fun createInvite(
    schoolId: String,
    targetEmail: String,
    role: SchoolRole,
  ): Result<String> {
    val cleanSchoolId = schoolId.trim()
    val cleanEmail = targetEmail.trim().lowercase()
    val inviteCode = "INV_${UUID.randomUUID().toString().replace("-", "").take(10).uppercase()}"
    val path = "schools/$cleanSchoolId/invites/$inviteCode"
    return try {
      val uid = requireUserId()
      val actorName = auth.currentUser?.displayName?.takeIf { it.isNotBlank() } ?: requireUserEmail()
      require(role != SchoolRole.PRINCIPAL) { "Invites cannot assign PRINCIPAL role." }
      validateId(cleanSchoolId, "School ID")
      require(cleanEmail.length in 5..120 && cleanEmail.contains("@")) {
        "Valid target Google email is required."
      }

      val auditId = "aud_inv_${UUID.randomUUID().toString().replace("-", "").take(12)}"
      val expiresAt = Timestamp(Date(System.currentTimeMillis() + 7L * 24L * 3600_000L))
      val schoolRef = db.collection("schools").document(cleanSchoolId)
      val batch = db.batch()
      batch.set(
        schoolRef.collection("invites").document(inviteCode),
        mapOf(
          "schoolId" to cleanSchoolId,
          "assignedRole" to role.name,
          "targetEmail" to cleanEmail,
          "assignedClassIds" to emptyList<String>(),
          "assignedSubjects" to emptyList<String>(),
          "used" to false,
          "createdByUid" to uid,
          "lastAuditId" to auditId,
          "createdAt" to FieldValue.serverTimestamp(),
          "expiresAt" to expiresAt,
        ),
      )
      batch.set(
        schoolRef.collection("audit_logs").document(auditId),
        mapOf(
          "schoolId" to cleanSchoolId,
          "actorUid" to uid,
          "actorName" to actorName,
          "actorRole" to SchoolRole.PRINCIPAL.name,
          "actionType" to "CREATE",
          "targetCollection" to "invites",
          "targetId" to inviteCode,
          "outcome" to "SUCCESS",
          "summary" to "Created ${role.name} invite for $cleanEmail",
          "timestamp" to FieldValue.serverTimestamp(),
        ),
      )
      batch.commit().await()
      Result.success(inviteCode)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.CREATE, path)
      Result.failure(e)
    }
  }

  suspend fun acceptInvite(schoolId: String, inviteCode: String): Result<Unit> {
    val cleanSchoolId = schoolId.trim()
    val cleanCode = inviteCode.trim()
    val path = "schools/$cleanSchoolId/invites/$cleanCode"
    return try {
      val uid = requireUserId()
      val email = requireUserEmail()
      val displayName = auth.currentUser?.displayName?.takeIf { it.isNotBlank() } ?: email
      validateId(cleanSchoolId, "School ID")
      validateId(cleanCode, "Invite Code")

      db.runTransaction { tx ->
          val schoolRef = db.collection("schools").document(cleanSchoolId)
          val invRef = schoolRef.collection("invites").document(cleanCode)
          val invSnap = tx.get(invRef)
          check(invSnap.exists()) { "Invite not found." }
          check(invSnap.getBoolean("used") == false) { "Invite already used." }

          val assignedRole =
            invSnap.getString("assignedRole") ?: error("Missing assignedRole in invite")
          val classIds =
            (invSnap.get("assignedClassIds") as? List<*>)?.filterIsInstance<String>() ?: emptyList()
          val subjects =
            (invSnap.get("assignedSubjects") as? List<*>)?.filterIsInstance<String>() ?: emptyList()

          tx.update(
            invRef,
            mapOf(
              "used" to true,
              "usedByUid" to uid,
              "usedAt" to FieldValue.serverTimestamp(),
            ),
          )
          tx.set(
            schoolRef.collection("members").document(uid),
            mapOf(
              "uid" to uid,
              "schoolId" to cleanSchoolId,
              "role" to assignedRole,
              "isActive" to true,
              "inviteCode" to cleanCode,
              "assignedClassIds" to classIds,
              "assignedSubjects" to subjects,
              "version" to 1L,
              "joinedAt" to FieldValue.serverTimestamp(),
              "updatedAt" to FieldValue.serverTimestamp(),
            ),
          )
          tx.set(
            db.collection("school_memberships").document(uid),
            mapOf(
              "uid" to uid,
              "schoolId" to cleanSchoolId,
              "role" to assignedRole,
              "isActive" to true,
              "email" to email,
              "displayName" to displayName,
              "version" to 1L,
              "joinedAt" to FieldValue.serverTimestamp(),
              "updatedAt" to FieldValue.serverTimestamp(),
            ),
          )
          null
        }
        .await()

      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.WRITE, path)
      Result.failure(e)
    }
  }

  fun observeStudents(schoolId: String, role: SchoolRole, assignedClassIds: List<String>): Flow<List<StudentRecord>> = flow {
    val uid = requireUserId()
    val path = "schools/$schoolId/students"
    if (role == SchoolRole.ACCOUNTANT || role == SchoolRole.TECH_ADMIN) {
      emit(emptyList())
      return@flow
    }
    val baseQuery = db.collection("schools").document(schoolId).collection("students")
    val alignedQuery =
      if (role == SchoolRole.TEACHER) {
        if (assignedClassIds.isEmpty()) {
          emit(emptyList())
          return@flow
        }
        baseQuery.whereIn("classId", assignedClassIds.take(10))
      } else {
        baseQuery
      }

    emitAll(
      alignedQuery
        .snapshots()
        .map { snapshot ->
          snapshot.toObjects(
            StudentRecord::class.java,
            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
          )
        }
        .catch { error ->
          val firestoreError =
            generateSequence(error) { it.cause }
              .filterIsInstance<FirebaseFirestoreException>()
              .firstOrNull()
          if (firestoreError == null && error is CancellationException) throw error
          val exToLog = firestoreError ?: (error as? Exception)
          if (exToLog != null && auth.currentUser?.uid == uid) {
            handleFirestoreError(exToLog, OperationType.LIST, path)
          }
          throw error
        }
    )
  }

  suspend fun addTestStudentWithAudit(
    schoolId: String,
    actorRole: SchoolRole,
    fullName: String,
    classId: String,
  ): Result<String> {
    val studentId = "stu_${UUID.randomUUID().toString().replace("-", "").take(10)}"
    val cleanClassId = classId.trim()
    val cleanName = fullName.trim()
    val path = "schools/$schoolId/students/$studentId"
    return try {
      val uid = requireUserId()
      val actorName = auth.currentUser?.displayName?.takeIf { it.isNotBlank() } ?: requireUserEmail()
      validateId(schoolId, "School ID")
      validateId(cleanClassId, "Class ID")
      require(cleanName.length in 2..100) { "Student name must be 2-100 characters." }

      val auditId = "aud_stu_${UUID.randomUUID().toString().replace("-", "").take(12)}"
      val schoolRef = db.collection("schools").document(schoolId)
      val batch = db.batch()
      batch.set(
        schoolRef.collection("students").document(studentId),
        mapOf(
          "schoolId" to schoolId,
          "classId" to cleanClassId,
          "fullName" to cleanName,
          "status" to "ACTIVE",
          "version" to 1L,
          "updatedByUid" to uid,
          "lastAuditId" to auditId,
          "createdAt" to FieldValue.serverTimestamp(),
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      )
      batch.set(
        schoolRef.collection("audit_logs").document(auditId),
        mapOf(
          "schoolId" to schoolId,
          "actorUid" to uid,
          "actorName" to actorName,
          "actorRole" to actorRole.name,
          "actionType" to "CREATE",
          "targetCollection" to "students",
          "targetId" to studentId,
          "outcome" to "SUCCESS",
          "summary" to "Phase 1 sync test student: $cleanName",
          "timestamp" to FieldValue.serverTimestamp(),
        ),
      )
      batch.commit().await()
      Result.success(studentId)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.CREATE, path)
      Result.failure(e)
    }
  }

  suspend fun probeCrossSchoolAccess(otherSchoolId: String): Result<IsolationProbeOutcome> {
    val cleanOtherId = otherSchoolId.trim()
    val path = "schools/$cleanOtherId/students"
    return try {
      requireUserId()
      validateId(cleanOtherId, "Target School ID")
      val snap = db.collection("schools").document(cleanOtherId).collection("students").get(Source.SERVER).await()
      Result.success(IsolationProbeOutcome.UnexpectedlyAllowed(snap.size()))
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.LIST, path)
      val firestoreEx =
        generateSequence<Throwable>(e) { it.cause }
          .filterIsInstance<FirebaseFirestoreException>()
          .firstOrNull()
      if (firestoreEx?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
        Result.success(
          IsolationProbeOutcome.DeniedByRules(
            firestoreEx.message ?: "PERMISSION_DENIED"
          )
        )
      } else {
        Result.failure(e)
      }
    }
  }
}
