package com.example.data.sync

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
import com.example.data.local.SyncState
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import org.json.JSONObject

object SyncPayloadMapper {

  fun snapshotToJson(doc: DocumentSnapshot): String {
    val data = doc.getData(DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) ?: emptyMap()
    val json = JSONObject()
    data.forEach { (k, v) ->
      when (v) {
        is com.google.firebase.Timestamp -> json.put(k, v.toDate().time)
        is List<*> -> json.put(k, org.json.JSONArray(v))
        else -> json.put(k, v)
      }
    }
    return json.toString()
  }

  private fun tsMillis(doc: DocumentSnapshot, field: String): Long {
    return doc.getTimestamp(field, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time
      ?: System.currentTimeMillis()
  }

  fun docToStudent(doc: DocumentSnapshot): LocalStudentEntity? {
    if (!doc.exists()) return null
    val schoolId = doc.getString("schoolId") ?: return null
    return LocalStudentEntity(
      id = doc.id,
      schoolId = schoolId,
      classId = doc.getString("classId").orEmpty(),
      fullName = doc.getString("fullName").orEmpty(),
      status = doc.getString("status") ?: "ACTIVE",
      version = doc.getLong("version") ?: 1L,
      updatedByUid = doc.getString("updatedByUid").orEmpty(),
      syncState = SyncState.SYNCED,
      updatedAtMillis = tsMillis(doc, "updatedAt"),
    )
  }

  fun docToBilling(doc: DocumentSnapshot): LocalStudentBillingEntity? {
    if (!doc.exists()) return null
    val schoolId = doc.getString("schoolId") ?: return null
    return LocalStudentBillingEntity(
      id = doc.id,
      schoolId = schoolId,
      studentId = doc.getString("studentId") ?: doc.id,
      displayName = doc.getString("displayName").orEmpty(),
      gradeLabel = doc.getString("gradeLabel").orEmpty(),
      feeStatus = doc.getString("feeStatus") ?: "UNPAID",
      balanceIqd = (doc.get("balanceIqd") as? Number)?.toDouble() ?: 0.0,
      version = doc.getLong("version") ?: 1L,
      updatedByUid = doc.getString("updatedByUid").orEmpty(),
      syncState = SyncState.SYNCED,
      updatedAtMillis = tsMillis(doc, "updatedAt"),
    )
  }

  fun docToClass(doc: DocumentSnapshot): LocalClassEntity? {
    if (!doc.exists()) return null
    val schoolId = doc.getString("schoolId") ?: return null
    return LocalClassEntity(
      id = doc.id,
      schoolId = schoolId,
      classId = doc.getString("classId") ?: doc.id,
      gradeName = doc.getString("gradeName").orEmpty(),
      sectionName = doc.getString("sectionName").orEmpty(),
      version = doc.getLong("version") ?: 1L,
      syncState = SyncState.SYNCED,
      updatedAtMillis = tsMillis(doc, "updatedAt"),
    )
  }

  fun docToMember(doc: DocumentSnapshot): LocalMemberEntity? {
    if (!doc.exists()) return null
    val schoolId = doc.getString("schoolId") ?: return null
    val classes = (doc.get("assignedClassIds") as? List<*>)?.filterIsInstance<String>().orEmpty()
    val subjects = (doc.get("assignedSubjects") as? List<*>)?.filterIsInstance<String>().orEmpty()
    return LocalMemberEntity(
      id = doc.id,
      uid = doc.getString("uid") ?: doc.id,
      schoolId = schoolId,
      role = doc.getString("role") ?: "ADMIN_STAFF",
      isActive = doc.getBoolean("isActive") ?: true,
      assignedClassIdsCsv = classes.joinToString(","),
      assignedSubjectsCsv = subjects.joinToString(","),
      version = doc.getLong("version") ?: 1L,
      updatedAtMillis = tsMillis(doc, "updatedAt"),
    )
  }

  fun docToAttendance(doc: DocumentSnapshot): LocalAttendanceEntity? {
    if (!doc.exists()) return null
    val schoolId = doc.getString("schoolId") ?: return null
    return LocalAttendanceEntity(
      id = doc.id,
      schoolId = schoolId,
      classId = doc.getString("classId").orEmpty(),
      studentId = doc.getString("studentId").orEmpty(),
      studentName = doc.getString("studentName").orEmpty(),
      dateIso = doc.getString("dateIso").orEmpty(),
      state = doc.getString("state") ?: "PRESENT",
      recordedByUid = doc.getString("recordedByUid").orEmpty(),
      version = doc.getLong("version") ?: 1L,
      syncState = SyncState.SYNCED,
      updatedAtMillis = tsMillis(doc, "updatedAt"),
    )
  }

  fun docToGrade(doc: DocumentSnapshot): LocalGradeEntity? {
    if (!doc.exists()) return null
    val schoolId = doc.getString("schoolId") ?: return null
    return LocalGradeEntity(
      id = doc.id,
      schoolId = schoolId,
      studentId = doc.getString("studentId").orEmpty(),
      studentName = doc.getString("studentName").orEmpty(),
      classId = doc.getString("classId").orEmpty(),
      subject = doc.getString("subject").orEmpty(),
      teacherUid = doc.getString("teacherUid").orEmpty(),
      score = (doc.get("score") as? Number)?.toDouble() ?: 0.0,
      isApproved = doc.getBoolean("isApproved") ?: false,
      reviewNote = doc.getString("reviewNote").orEmpty(),
      version = doc.getLong("version") ?: 1L,
      updatedByUid = doc.getString("updatedByUid").orEmpty(),
      syncState = SyncState.SYNCED,
      updatedAtMillis = tsMillis(doc, "updatedAt"),
    )
  }

  fun docToCalendarEvent(doc: DocumentSnapshot): LocalCalendarEventEntity? {
    if (!doc.exists()) return null
    val schoolId = doc.getString("schoolId") ?: return null
    return LocalCalendarEventEntity(
      id = doc.id,
      schoolId = schoolId,
      title = doc.getString("title").orEmpty(),
      eventType = doc.getString("eventType") ?: "ACADEMIC_EVENT",
      dateIso = doc.getString("dateIso").orEmpty(),
      timeSlot = doc.getString("timeSlot").orEmpty(),
      classId = doc.getString("classId") ?: "ALL",
      createdByUid = doc.getString("createdByUid").orEmpty(),
      version = doc.getLong("version") ?: 1L,
      syncState = SyncState.SYNCED,
      updatedAtMillis = tsMillis(doc, "updatedAt"),
    )
  }

  fun docToFinance(doc: DocumentSnapshot): LocalFinanceEntity? {
    if (!doc.exists()) return null
    val schoolId = doc.getString("schoolId") ?: return null
    return LocalFinanceEntity(
      id = doc.id,
      schoolId = schoolId,
      type = doc.getString("type") ?: "INCOME",
      amountIqd = (doc.get("amountIqd") as? Number)?.toDouble() ?: 0.0,
      category = doc.getString("category").orEmpty(),
      description = doc.getString("description").orEmpty(),
      isApproved = doc.getBoolean("isApproved") ?: false,
      approvedByUid = doc.getString("approvedByUid").orEmpty(),
      createdByUid = doc.getString("createdByUid").orEmpty(),
      version = doc.getLong("version") ?: 1L,
      syncState = SyncState.SYNCED,
      updatedAtMillis = tsMillis(doc, "updatedAt"),
    )
  }

  fun docToEdu(doc: DocumentSnapshot): LocalEduMaterialEntity? {
    if (!doc.exists()) return null
    val schoolId = doc.getString("schoolId") ?: return null
    return LocalEduMaterialEntity(
      id = doc.id,
      schoolId = schoolId,
      teacherUid = doc.getString("teacherUid").orEmpty(),
      classId = doc.getString("classId") ?: "ALL",
      subject = doc.getString("subject").orEmpty(),
      materialType = doc.getString("materialType") ?: "LESSON_PLAN",
      title = doc.getString("title").orEmpty(),
      body = doc.getString("body").orEmpty(),
      isSchoolWide = doc.getBoolean("isSchoolWide") ?: false,
      status = doc.getString("status") ?: "PUBLISHED",
      version = doc.getLong("version") ?: 1L,
      updatedByUid = doc.getString("updatedByUid").orEmpty(),
      syncState = SyncState.SYNCED,
      updatedAtMillis = tsMillis(doc, "updatedAt"),
    )
  }

  fun docToDso(doc: DocumentSnapshot): LocalDigitalOfficeDocEntity? {
    if (!doc.exists()) return null
    val schoolId = doc.getString("schoolId") ?: return null
    return LocalDigitalOfficeDocEntity(
      id = doc.id,
      schoolId = schoolId,
      docType = doc.getString("docType") ?: "OUTGOING",
      category = doc.getString("category") ?: "GENERAL",
      refNumber = doc.getString("refNumber").orEmpty(),
      title = doc.getString("title").orEmpty(),
      body = doc.getString("body").orEmpty(),
      counterparty = doc.getString("counterparty").orEmpty(),
      trackingStatus = doc.getString("trackingStatus") ?: "REGISTERED",
      isCircular = doc.getBoolean("isCircular") ?: false,
      createdByUid = doc.getString("createdByUid").orEmpty(),
      version = doc.getLong("version") ?: 1L,
      syncState = SyncState.SYNCED,
      updatedAtMillis = tsMillis(doc, "updatedAt"),
    )
  }

  fun docToAudit(doc: DocumentSnapshot): LocalAuditLogEntity? {
    if (!doc.exists()) return null
    val schoolId = doc.getString("schoolId") ?: return null
    return LocalAuditLogEntity(
      id = doc.id,
      schoolId = schoolId,
      actorUid = doc.getString("actorUid").orEmpty(),
      actorName = doc.getString("actorName").orEmpty(),
      actorRole = doc.getString("actorRole").orEmpty(),
      actionType = doc.getString("actionType").orEmpty(),
      targetCollection = doc.getString("targetCollection").orEmpty(),
      targetId = doc.getString("targetId").orEmpty(),
      outcome = doc.getString("outcome").orEmpty(),
      summary = doc.getString("summary").orEmpty(),
      timestampMillis = tsMillis(doc, "timestamp"),
      isServerConfirmed = true,
    )
  }

  fun buildFirestoreWriteMap(
    collection: String,
    schoolId: String,
    entityId: String,
    actorUid: String,
    operation: String,
    targetVersion: Long,
    auditId: String,
    payloadJson: String,
  ): Map<String, Any> {
    val j = JSONObject(payloadJson)
    val isCreate = operation == "CREATE"
    val base = mutableMapOf<String, Any>(
      "version" to targetVersion,
      "lastAuditId" to auditId,
      "updatedAt" to FieldValue.serverTimestamp(),
    )
    if (isCreate) {
      base["schoolId"] = schoolId
      base["createdAt"] = FieldValue.serverTimestamp()
    }

    when (collection) {
      "students" -> {
        base["classId"] = j.optString("classId")
        base["fullName"] = j.optString("fullName")
        base["status"] = j.optString("status", "ACTIVE")
        base["updatedByUid"] = actorUid
      }
      "student_billing_profiles" -> {
        if (isCreate) base["studentId"] = j.optString("studentId", entityId)
        base["displayName"] = j.optString("displayName")
        base["gradeLabel"] = j.optString("gradeLabel")
        base["feeStatus"] = j.optString("feeStatus", "UNPAID")
        base["balanceIqd"] = j.optDouble("balanceIqd", 0.0)
        base["updatedByUid"] = actorUid
      }
      "classes" -> {
        if (isCreate) base["classId"] = entityId
        base["gradeName"] = j.optString("gradeName")
        base["sectionName"] = j.optString("sectionName")
      }
      "attendance" -> {
        base["classId"] = j.optString("classId")
        if (isCreate) base["studentId"] = j.optString("studentId")
        base["studentName"] = j.optString("studentName")
        base["dateIso"] = j.optString("dateIso")
        base["state"] = j.optString("state", "PRESENT")
        base["recordedByUid"] = actorUid
      }
      "grades" -> {
        if (isCreate) {
          base["studentId"] = j.optString("studentId")
          base["studentName"] = j.optString("studentName")
          base["classId"] = j.optString("classId")
          base["subject"] = j.optString("subject")
          base["teacherUid"] = j.optString("teacherUid", actorUid)
        }
        base["score"] = j.optDouble("score", 0.0)
        base["isApproved"] = j.optBoolean("isApproved", false)
        base["reviewNote"] = j.optString("reviewNote", "")
        base["updatedByUid"] = actorUid
      }
      "calendar_events" -> {
        if (isCreate) base["createdByUid"] = actorUid
        base["title"] = j.optString("title")
        base["eventType"] = j.optString("eventType", "ACADEMIC_EVENT")
        base["dateIso"] = j.optString("dateIso")
        base["timeSlot"] = j.optString("timeSlot")
        base["classId"] = j.optString("classId", "ALL")
      }
      "finance_records" -> {
        if (isCreate) {
          base["createdByUid"] = actorUid
          base["type"] = j.optString("type", "INCOME")
          base["amountIqd"] = j.optDouble("amountIqd", 0.0)
          base["category"] = j.optString("category")
          base["description"] = j.optString("description")
          base["isApproved"] = false
        } else if (operation == "APPROVE") {
          return mapOf(
            "isApproved" to true,
            "approvedByUid" to actorUid,
            "version" to targetVersion,
            "lastAuditId" to auditId,
            "updatedAt" to FieldValue.serverTimestamp(),
          )
        } else {
          base["type"] = j.optString("type", "INCOME")
          base["amountIqd"] = j.optDouble("amountIqd", 0.0)
          base["category"] = j.optString("category")
          base["description"] = j.optString("description")
          base["isApproved"] = j.optBoolean("isApproved", false)
        }
      }
      "edu_materials" -> {
        if (isCreate) {
          base["teacherUid"] = j.optString("teacherUid", actorUid)
          base["classId"] = j.optString("classId", "ALL")
          base["subject"] = j.optString("subject")
          base["isSchoolWide"] = j.optBoolean("isSchoolWide", false)
        }
        base["materialType"] = j.optString("materialType", "LESSON_PLAN")
        base["title"] = j.optString("title")
        base["body"] = j.optString("body")
        base["status"] = j.optString("status", "PUBLISHED")
        base["updatedByUid"] = actorUid
      }
      "digital_office_docs" -> {
        if (isCreate) base["createdByUid"] = actorUid
        base["docType"] = j.optString("docType", "OUTGOING")
        base["category"] = j.optString("category", "GENERAL")
        base["refNumber"] = j.optString("refNumber")
        base["title"] = j.optString("title")
        base["body"] = j.optString("body")
        base["counterparty"] = j.optString("counterparty")
        base["trackingStatus"] = j.optString("trackingStatus", "REGISTERED")
        base["isCircular"] = j.optBoolean("isCircular", false)
      }
    }
    return base
  }
}
