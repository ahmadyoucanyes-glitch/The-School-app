package com.example.core.rbac

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FactCheck
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Grade
import androidx.compose.material.icons.filled.Groups
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.data.model.SchoolRole

enum class SchoolSection(
  val code: String,
  val arabicTitle: String,
  val shortLabel: String,
  val icon: ImageVector,
) {
  ADM("ADM", "الإدارة والحوكمة", "الإدارة", Icons.Filled.AdminPanelSettings),
  STD("STD", "إدارة الطلاب", "الطلاب", Icons.Filled.Groups),
  TCH("TCH", "الهيئة التدريسية", "المعلمون", Icons.Filled.Badge),
  ATT("ATT", "الحضور والغياب", "الحضور", Icons.AutoMirrored.Filled.FactCheck),
  GRD("GRD", "الدرجات والنتائج", "الدرجات", Icons.Filled.Grade),
  CAL("CAL", "التقويم والجدول", "التقويم", Icons.Filled.CalendarMonth),
  FIN("FIN", "الإدارة المالية", "المالية", Icons.Filled.AccountBalanceWallet),
  EDU("EDU", "المحتوى التعليمي", "التعليم", Icons.AutoMirrored.Filled.MenuBook),
  DSO("DSO", "المكتب الرقمي", "المكتب", Icons.Filled.Description),
  ANA("ANA", "التحليلات والمزامنة", "التحليلات", Icons.Filled.Analytics),
}

object SchoolPermissionPolicy {

  fun visibleSections(role: SchoolRole): List<SchoolSection> {
    return when (role) {
      SchoolRole.PRINCIPAL -> SchoolSection.entries
      SchoolRole.VICE_PRINCIPAL -> SchoolSection.entries
      SchoolRole.ADMIN_STAFF ->
        listOf(
          SchoolSection.ADM,
          SchoolSection.STD,
          SchoolSection.ATT,
          SchoolSection.CAL,
          SchoolSection.EDU,
          SchoolSection.DSO,
          SchoolSection.ANA,
        )
      SchoolRole.TEACHER ->
        listOf(
          SchoolSection.STD,
          SchoolSection.ATT,
          SchoolSection.GRD,
          SchoolSection.CAL,
          SchoolSection.EDU,
          SchoolSection.DSO,
          SchoolSection.ANA,
        )
      SchoolRole.ACCOUNTANT ->
        listOf(
          SchoolSection.FIN,
          SchoolSection.CAL,
          SchoolSection.DSO,
          SchoolSection.ANA,
        )
      SchoolRole.TECH_ADMIN ->
        listOf(
          SchoolSection.ADM,
          SchoolSection.TCH,
          SchoolSection.CAL,
          SchoolSection.DSO,
          SchoolSection.ANA,
        )
    }
  }

  fun defaultSection(role: SchoolRole): SchoolSection = visibleSections(role).first()

  fun canWriteStudents(role: SchoolRole): Boolean =
    role in listOf(SchoolRole.PRINCIPAL, SchoolRole.VICE_PRINCIPAL, SchoolRole.ADMIN_STAFF)

  fun canManageClasses(role: SchoolRole): Boolean =
    role in listOf(SchoolRole.PRINCIPAL, SchoolRole.VICE_PRINCIPAL, SchoolRole.ADMIN_STAFF)

  fun canRecordAttendance(role: SchoolRole): Boolean =
    role in listOf(SchoolRole.PRINCIPAL, SchoolRole.VICE_PRINCIPAL, SchoolRole.ADMIN_STAFF, SchoolRole.TEACHER)

  fun canCreateGrades(role: SchoolRole): Boolean =
    role in listOf(SchoolRole.PRINCIPAL, SchoolRole.TEACHER)

  fun canApproveGrades(role: SchoolRole): Boolean = role == SchoolRole.PRINCIPAL

  fun canReviewGrades(role: SchoolRole): Boolean = role == SchoolRole.VICE_PRINCIPAL

  fun canCreateFinance(role: SchoolRole): Boolean = role == SchoolRole.ACCOUNTANT

  fun canApproveFinance(role: SchoolRole): Boolean = role == SchoolRole.PRINCIPAL

  fun canWriteBillingProfiles(role: SchoolRole): Boolean =
    role in listOf(SchoolRole.PRINCIPAL, SchoolRole.ADMIN_STAFF, SchoolRole.ACCOUNTANT)

  fun canWriteEdu(role: SchoolRole): Boolean =
    role in listOf(SchoolRole.PRINCIPAL, SchoolRole.VICE_PRINCIPAL, SchoolRole.TEACHER)

  fun canWriteCalendarSchoolWide(role: SchoolRole): Boolean =
    role in listOf(SchoolRole.PRINCIPAL, SchoolRole.VICE_PRINCIPAL, SchoolRole.ADMIN_STAFF)

  fun canWriteDigitalOffice(role: SchoolRole): Boolean =
    role in listOf(SchoolRole.PRINCIPAL, SchoolRole.VICE_PRINCIPAL, SchoolRole.ADMIN_STAFF, SchoolRole.ACCOUNTANT)
}
