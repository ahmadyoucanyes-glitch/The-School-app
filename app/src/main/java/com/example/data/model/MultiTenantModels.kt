package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.PropertyName
import com.google.firebase.firestore.ServerTimestamp

enum class SchoolRole(val arabicLabel: String) {
  PRINCIPAL("مدير المدرسة"),
  VICE_PRINCIPAL("معاون المدير"),
  TEACHER("المعلم"),
  ADMIN_STAFF("الموظف الإداري"),
  ACCOUNTANT("المحاسب"),
  TECH_ADMIN("المسؤول التقني");

  companion object {
    fun fromWire(raw: String?): SchoolRole {
      return entries.firstOrNull { it.name == raw } ?: ADMIN_STAFF
    }

    val invitableRoles: List<SchoolRole> =
      listOf(VICE_PRINCIPAL, TEACHER, ADMIN_STAFF, ACCOUNTANT, TECH_ADMIN)
  }
}

@Keep
@IgnoreExtraProperties
data class GlobalMembership(
  @DocumentId val id: String = "",
  val uid: String = "",
  val schoolId: String = "",
  val role: String = "",
  @get:PropertyName("isActive") @PropertyName("isActive") val active: Boolean = true,
  val email: String = "",
  val displayName: String = "",
  val version: Long = 1L,
  @ServerTimestamp val joinedAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null,
) {
  fun parsedRole(): SchoolRole = SchoolRole.fromWire(role)
}

@Keep
@IgnoreExtraProperties
data class SchoolTenant(
  @DocumentId val id: String = "",
  val schoolId: String = "",
  val name: String = "",
  val governorate: String = "",
  val academicYear: String = "",
  val createdByUid: String = "",
  val activePrincipalCount: Long = 1L,
  val version: Long = 1L,
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class SchoolMember(
  @DocumentId val id: String = "",
  val uid: String = "",
  val schoolId: String = "",
  val role: String = "",
  @get:PropertyName("isActive") @PropertyName("isActive") val active: Boolean = true,
  val assignedClassIds: List<String> = emptyList(),
  val assignedSubjects: List<String> = emptyList(),
  val version: Long = 1L,
  @ServerTimestamp val joinedAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null,
) {
  fun parsedRole(): SchoolRole = SchoolRole.fromWire(role)
}

@Keep
@IgnoreExtraProperties
data class StudentRecord(
  @DocumentId val id: String = "",
  val schoolId: String = "",
  val classId: String = "",
  val fullName: String = "",
  val status: String = "ACTIVE",
  val version: Long = 1L,
  val updatedByUid: String = "",
  val lastAuditId: String = "",
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class AuditLogEntry(
  @DocumentId val id: String = "",
  val schoolId: String = "",
  val actorUid: String = "",
  val actorName: String = "",
  val actorRole: String = "",
  val actionType: String = "",
  val targetCollection: String = "",
  val targetId: String = "",
  val outcome: String = "",
  val summary: String = "",
  @ServerTimestamp val timestamp: Timestamp? = null,
)
