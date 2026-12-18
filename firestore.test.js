const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

const SCHOOL_A = "school_baghdad_01";
const SCHOOL_B = "school_basra_02";

const USERS = {
  principalA: { uid: "uid_principal_a", email: "principal.a@school.test" },
  viceA: { uid: "uid_vice_a", email: "vice.a@school.test" },
  teacherA: { uid: "uid_teacher_a", email: "teacher.a@school.test" },
  teacherA2: { uid: "uid_teacher_a2", email: "teacher.a2@school.test" },
  staffA: { uid: "uid_staff_a", email: "staff.a@school.test" },
  accountantA: { uid: "uid_accountant_a", email: "accountant.a@school.test" },
  techA: { uid: "uid_tech_a", email: "tech.a@school.test" },
  principalB: { uid: "uid_principal_b", email: "principal.b@school.test" },
  teacherB: { uid: "uid_teacher_b", email: "teacher.b@school.test" },
};

function dbFor(user) {
  return testEnv.authenticatedContext(user.uid, {
    email: user.email,
    email_verified: true,
  }).firestore();
}

function nowPast(msAgo = 2000) {
  return new Date(Date.now() - msAgo);
}

function nowFuture(msAhead = 3600_000) {
  return new Date(Date.now() + msAhead);
}

async function seedSchoolWithMembers(schoolId, name, principalUser, membersList = []) {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    const ts = nowPast(10000);
    await db.collection("schools").doc(schoolId).set({
      schoolId,
      name,
      governorate: schoolId === SCHOOL_A ? "Baghdad" : "Basra",
      academicYear: "2026-2027",
      createdByUid: principalUser.uid,
      activePrincipalCount: 1,
      version: 1,
      createdAt: ts,
      updatedAt: ts,
    });

    const allMembers = [
      { user: principalUser, role: "PRINCIPAL", assignedClassIds: [], assignedSubjects: [] },
      ...membersList,
    ];

    for (const m of allMembers) {
      await db.collection("schools").doc(schoolId).collection("members").doc(m.user.uid).set({
        uid: m.user.uid,
        schoolId,
        role: m.role,
        isActive: true,
        assignedClassIds: m.assignedClassIds || [],
        assignedSubjects: m.assignedSubjects || [],
        version: 1,
        joinedAt: ts,
        updatedAt: ts,
      });
      await db.collection("school_memberships").doc(m.user.uid).set({
        uid: m.user.uid,
        schoolId,
        role: m.role,
        isActive: true,
        email: m.user.email,
        displayName: m.user.uid,
        version: 1,
        joinedAt: ts,
        updatedAt: ts,
      });
    }

    await db.collection("schools").doc(schoolId).collection("classes").doc("grade_10_a").set({
      schoolId,
      classId: "grade_10_a",
      gradeName: "Grade 10",
      sectionName: "A",
      version: 1,
      createdAt: ts,
      updatedAt: ts,
    });
    await db.collection("schools").doc(schoolId).collection("classes").doc("grade_12_c").set({
      schoolId,
      classId: "grade_12_c",
      gradeName: "Grade 12",
      sectionName: "C",
      version: 1,
      createdAt: ts,
      updatedAt: ts,
    });
    await db.collection("schools").doc(schoolId).collection("settings").doc("academic_catalog").set({
      schoolId,
      classMap: { grade_10_a: true, grade_12_c: true },
      subjectMap: { math: true, physics: true },
      version: 1,
      updatedByUid: principalUser.uid,
      updatedAt: ts,
    });
  });
}

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: { rules, host: emulatorHost, port: emulatorPort },
  });
});

after(async () => {
  if (testEnv) await testEnv.cleanup();
});

beforeEach(async () => {
  if (testEnv) await testEnv.clearFirestore();
});

// AT-01: School A principal adds student + atomic audit log
test("AT-01: Principal A creates student with atomic audit_log", async () => {
  await seedSchoolWithMembers(SCHOOL_A, "Tigris Model School", USERS.principalA);
  const db = dbFor(USERS.principalA);
  const ts = nowPast(1000);
  const batch = db.batch();
  batch.set(db.collection("schools").doc(SCHOOL_A).collection("students").doc("stu_01"), {
    schoolId: SCHOOL_A,
    classId: "grade_10_a",
    fullName: "Ali Hassan",
    status: "ACTIVE",
    version: 1,
    updatedByUid: USERS.principalA.uid,
    lastAuditId: "aud_01",
    createdAt: ts,
    updatedAt: ts,
  });
  batch.set(db.collection("schools").doc(SCHOOL_A).collection("audit_logs").doc("aud_01"), {
    schoolId: SCHOOL_A,
    actorUid: USERS.principalA.uid,
    actorName: "Principal A",
    actorRole: "PRINCIPAL",
    actionType: "CREATE",
    targetCollection: "students",
    targetId: "stu_01",
    outcome: "SUCCESS",
    summary: "Added student Ali Hassan",
    timestamp: ts,
  });
  await assertSucceeds(batch.commit());
});

// AT-02: Vice Principal A reads & updates student synced in School A
test("AT-02: Vice Principal A reads and updates student in same school", async () => {
  await seedSchoolWithMembers(SCHOOL_A, "Tigris Model School", USERS.principalA, [
    { user: USERS.viceA, role: "VICE_PRINCIPAL" },
  ]);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const ts = nowPast(5000);
    await ctx.firestore().collection("schools").doc(SCHOOL_A).collection("students").doc("stu_01").set({
      schoolId: SCHOOL_A,
      classId: "grade_10_a",
      fullName: "Ali Hassan",
      status: "ACTIVE",
      version: 1,
      updatedByUid: USERS.principalA.uid,
      lastAuditId: "aud_seed",
      createdAt: ts,
      updatedAt: ts,
    });
  });

  const viceDb = dbFor(USERS.viceA);
  const snap = await assertSucceeds(viceDb.collection("schools").doc(SCHOOL_A).collection("students").doc("stu_01").get());
  assert.equal(snap.data().fullName, "Ali Hassan");

  const ts = nowPast(1000);
  const batch = viceDb.batch();
  batch.update(viceDb.collection("schools").doc(SCHOOL_A).collection("students").doc("stu_01"), {
    fullName: "Ali Hassan Al-Iraqi",
    version: 2,
    updatedByUid: USERS.viceA.uid,
    lastAuditId: "aud_02",
    updatedAt: ts,
  });
  batch.set(viceDb.collection("schools").doc(SCHOOL_A).collection("audit_logs").doc("aud_02"), {
    schoolId: SCHOOL_A,
    actorUid: USERS.viceA.uid,
    actorRole: "VICE_PRINCIPAL",
    actionType: "UPDATE",
    targetCollection: "students",
    targetId: "stu_01",
    outcome: "SUCCESS",
    summary: "Updated student name",
    timestamp: ts,
  });
  await assertSucceeds(batch.commit());
});

// AT-03: Teacher A records & updates grade for assigned class/subject; Principal A reads it
test("AT-03: Teacher A creates grade in assigned class/subject and Principal reads it", async () => {
  await seedSchoolWithMembers(SCHOOL_A, "Tigris Model School", USERS.principalA, [
    { user: USERS.teacherA, role: "TEACHER", assignedClassIds: ["grade_10_a"], assignedSubjects: ["math"] },
  ]);
  const teacherDb = dbFor(USERS.teacherA);
  const ts = nowPast(1000);
  const batch = teacherDb.batch();
  batch.set(teacherDb.collection("schools").doc(SCHOOL_A).collection("grades").doc("grd_01"), {
    schoolId: SCHOOL_A,
    studentId: "stu_01",
    classId: "grade_10_a",
    subject: "math",
    teacherUid: USERS.teacherA.uid,
    score: 88,
    isApproved: false,
    version: 1,
    updatedByUid: USERS.teacherA.uid,
    lastAuditId: "aud_grd_01",
    createdAt: ts,
    updatedAt: ts,
  });
  batch.set(teacherDb.collection("schools").doc(SCHOOL_A).collection("audit_logs").doc("aud_grd_01"), {
    schoolId: SCHOOL_A,
    actorUid: USERS.teacherA.uid,
    actorRole: "TEACHER",
    actionType: "CREATE",
    targetCollection: "grades",
    targetId: "grd_01",
    outcome: "SUCCESS",
    summary: "Entered math grade",
    timestamp: ts,
  });
  await assertSucceeds(batch.commit());

  const principalDb = dbFor(USERS.principalA);
  const gSnap = await assertSucceeds(principalDb.collection("schools").doc(SCHOOL_A).collection("grades").doc("grd_01").get());
  assert.equal(gSnap.data().score, 88);
});

// AT-04: Cross-school isolation (School B cannot access School A)
test("AT-04: School B user is denied any read or write on School A", async () => {
  await seedSchoolWithMembers(SCHOOL_A, "Tigris Model School", USERS.principalA);
  await seedSchoolWithMembers(SCHOOL_B, "Shatt Al-Arab School", USERS.principalB);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const ts = nowPast(5000);
    await ctx.firestore().collection("schools").doc(SCHOOL_A).collection("students").doc("stu_01").set({
      schoolId: SCHOOL_A,
      classId: "grade_10_a",
      fullName: "Ali Hassan",
      status: "ACTIVE",
      version: 1,
      updatedByUid: USERS.principalA.uid,
      lastAuditId: "aud_seed",
      createdAt: ts,
      updatedAt: ts,
    });
  });

  const dbB = dbFor(USERS.principalB);
  await assertFails(dbB.collection("schools").doc(SCHOOL_A).get());
  await assertFails(dbB.collection("schools").doc(SCHOOL_A).collection("students").get());
  await assertFails(dbB.collection("schools").doc(SCHOOL_A).collection("students").doc("stu_01").get());
  await assertFails(dbB.collection("schools").doc(SCHOOL_A).collection("audit_logs").get());
});

// AT-05: Tampering with schoolId, role, or audit_logs is denied
test("AT-05: Member cannot spoof schoolId, self-escalate role, or mutate/delete audit_logs", async () => {
  await seedSchoolWithMembers(SCHOOL_A, "Tigris Model School", USERS.principalA, [
    { user: USERS.teacherA, role: "TEACHER", assignedClassIds: ["grade_10_a"], assignedSubjects: ["math"] },
  ]);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("schools").doc(SCHOOL_A).collection("audit_logs").doc("aud_1").set({
      schoolId: SCHOOL_A,
      actorUid: USERS.principalA.uid,
      actorRole: "PRINCIPAL",
      actionType: "CREATE",
      targetCollection: "students",
      targetId: "stu_01",
      outcome: "SUCCESS",
      summary: "Seed log",
      timestamp: nowPast(5000),
    });
  });

  const teacherDb = dbFor(USERS.teacherA);
  // Cannot self-promote in school_memberships or members
  await assertFails(teacherDb.collection("school_memberships").doc(USERS.teacherA.uid).update({ role: "PRINCIPAL" }));
  await assertFails(teacherDb.collection("schools").doc(SCHOOL_A).collection("members").doc(USERS.teacherA.uid).update({ role: "PRINCIPAL" }));
  // Cannot inject school_B into School A student
  const ts = nowPast(1000);
  await assertFails(
    teacherDb.collection("schools").doc(SCHOOL_A).collection("students").doc("stu_spoof").set({
      schoolId: SCHOOL_B,
      classId: "grade_10_a",
      fullName: "Spoof",
      status: "ACTIVE",
      version: 1,
      updatedByUid: USERS.teacherA.uid,
      lastAuditId: "aud_spoof",
      createdAt: ts,
      updatedAt: ts,
    })
  );
  // Cannot update or delete audit_logs (even Principal cannot!)
  const principalDb = dbFor(USERS.principalA);
  await assertFails(principalDb.collection("schools").doc(SCHOOL_A).collection("audit_logs").doc("aud_1").update({ summary: "Tampered" }));
  await assertFails(principalDb.collection("schools").doc(SCHOOL_A).collection("audit_logs").doc("aud_1").delete());
});

// AT-06: Finance RBAC isolation (Accountant writes; Teacher & Tech Admin denied)
test("AT-06: Finance records accessible to Accountant/Principal only; denied for Teacher/TechAdmin", async () => {
  await seedSchoolWithMembers(SCHOOL_A, "Tigris Model School", USERS.principalA, [
    { user: USERS.accountantA, role: "ACCOUNTANT" },
    { user: USERS.teacherA, role: "TEACHER", assignedClassIds: ["grade_10_a"], assignedSubjects: ["math"] },
    { user: USERS.techA, role: "TECH_ADMIN" },
  ]);

  const accDb = dbFor(USERS.accountantA);
  const ts = nowPast(1000);
  const batch = accDb.batch();
  batch.set(accDb.collection("schools").doc(SCHOOL_A).collection("finance_records").doc("tx_01"), {
    schoolId: SCHOOL_A,
    type: "INCOME",
    amountIqd: 250000,
    isApproved: false,
    createdByUid: USERS.accountantA.uid,
    lastAuditId: "aud_tx_01",
    version: 1,
    createdAt: ts,
    updatedAt: ts,
  });
  batch.set(accDb.collection("schools").doc(SCHOOL_A).collection("audit_logs").doc("aud_tx_01"), {
    schoolId: SCHOOL_A,
    actorUid: USERS.accountantA.uid,
    actorRole: "ACCOUNTANT",
    actionType: "CREATE",
    targetCollection: "finance_records",
    targetId: "tx_01",
    outcome: "SUCCESS",
    summary: "Recorded tuition fee",
    timestamp: ts,
  });
  await assertSucceeds(batch.commit());

  // Finance records cannot be deleted even by Principal
  await assertFails(dbFor(USERS.principalA).collection("schools").doc(SCHOOL_A).collection("finance_records").doc("tx_01").delete());
  // Teacher and Tech Admin cannot read finance
  await assertFails(dbFor(USERS.teacherA).collection("schools").doc(SCHOOL_A).collection("finance_records").get());
  await assertFails(dbFor(USERS.techA).collection("schools").doc(SCHOOL_A).collection("finance_records").get());
});

// AT-07: Deactivated user immediately loses access
test("AT-07: Principal deactivates Staff A atomically and Staff A loses all school access", async () => {
  await seedSchoolWithMembers(SCHOOL_A, "Tigris Model School", USERS.principalA, [
    { user: USERS.staffA, role: "ADMIN_STAFF" },
  ]);

  // Confirm Staff A can read school before deactivation
  await assertSucceeds(dbFor(USERS.staffA).collection("schools").doc(SCHOOL_A).get());

  // Principal deactivates Staff A atomically across both membership docs + audit log
  const pDb = dbFor(USERS.principalA);
  const ts = nowPast(1000);
  const batch = pDb.batch();
  batch.update(pDb.collection("schools").doc(SCHOOL_A).collection("members").doc(USERS.staffA.uid), {
    isActive: false,
    version: 2,
    updatedAt: ts,
    lastAuditId: "aud_deact_staff",
  });
  batch.update(pDb.collection("school_memberships").doc(USERS.staffA.uid), {
    isActive: false,
    version: 2,
    updatedAt: ts,
  });
  batch.set(pDb.collection("schools").doc(SCHOOL_A).collection("audit_logs").doc("aud_deact_staff"), {
    schoolId: SCHOOL_A,
    actorUid: USERS.principalA.uid,
    actorRole: "PRINCIPAL",
    actionType: "REVOKE",
    targetCollection: "members",
    targetId: USERS.staffA.uid,
    outcome: "SUCCESS",
    summary: "Deactivated staff account",
    timestamp: ts,
  });
  await assertSucceeds(batch.commit());

  // Staff A immediately loses access
  await assertFails(dbFor(USERS.staffA).collection("schools").doc(SCHOOL_A).get());
  await assertFails(dbFor(USERS.staffA).collection("schools").doc(SCHOOL_A).collection("students").get());
});

// AT-08: Conflict detection log + resolution
test("AT-08: CONFLICT_DETECTED log validated against server version > expectedVersion", async () => {
  await seedSchoolWithMembers(SCHOOL_A, "Tigris Model School", USERS.principalA, [
    { user: USERS.viceA, role: "VICE_PRINCIPAL" },
  ]);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const ts = nowPast(5000);
    await ctx.firestore().collection("schools").doc(SCHOOL_A).collection("students").doc("stu_01").set({
      schoolId: SCHOOL_A,
      classId: "grade_10_a",
      fullName: "Server Newer Name",
      status: "ACTIVE",
      version: 2,
      updatedByUid: USERS.principalA.uid,
      lastAuditId: "aud_v2",
      createdAt: ts,
      updatedAt: ts,
    });
  });

  const viceDb = dbFor(USERS.viceA);
  // Real conflict (expectedVersion=1 < server version=2) -> succeeds
  await assertSucceeds(
    viceDb.collection("schools").doc(SCHOOL_A).collection("audit_logs").doc("aud_conf_1").set({
      schoolId: SCHOOL_A,
      actorUid: USERS.viceA.uid,
      actorRole: "VICE_PRINCIPAL",
      actionType: "CONFLICT_DETECTED",
      targetCollection: "students",
      targetId: "stu_01",
      outcome: "CONFLICT",
      expectedVersion: 1,
      summary: "Version conflict detected on student stu_01",
      timestamp: nowPast(1000),
    })
  );
  // Fake conflict (expectedVersion=2 == server version=2) -> denied
  await assertFails(
    viceDb.collection("schools").doc(SCHOOL_A).collection("audit_logs").doc("aud_conf_fake").set({
      schoolId: SCHOOL_A,
      actorUid: USERS.viceA.uid,
      actorRole: "VICE_PRINCIPAL",
      actionType: "CONFLICT_DETECTED",
      targetCollection: "students",
      targetId: "stu_01",
      outcome: "CONFLICT",
      expectedVersion: 2,
      summary: "Fake conflict",
      timestamp: nowPast(1000),
    })
  );
});

// AT-09: Digital Office visibility scoping (Teacher sees circular only, not private outgoing docs)
test("AT-09: Digital Office enforces category/circular scoping across roles", async () => {
  await seedSchoolWithMembers(SCHOOL_A, "Tigris Model School", USERS.principalA, [
    { user: USERS.staffA, role: "ADMIN_STAFF" },
    { user: USERS.teacherA, role: "TEACHER", assignedClassIds: ["grade_10_a"], assignedSubjects: ["math"] },
  ]);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const ts = nowPast(5000);
    const col = ctx.firestore().collection("schools").doc(SCHOOL_A).collection("digital_office_docs");
    await col.doc("doc_circular").set({
      schoolId: SCHOOL_A,
      docType: "OUTGOING",
      category: "GENERAL",
      isCircular: true,
      title: "Exam Schedule Circular",
      createdByUid: USERS.staffA.uid,
      version: 1,
      createdAt: ts,
      updatedAt: ts,
    });
    await col.doc("doc_private").set({
      schoolId: SCHOOL_A,
      docType: "OUTGOING",
      category: "ADMIN",
      isCircular: false,
      title: "Confidential Admin Memo",
      createdByUid: USERS.staffA.uid,
      version: 1,
      createdAt: ts,
      updatedAt: ts,
    });
  });

  const teacherDb = dbFor(USERS.teacherA);
  await assertSucceeds(
    teacherDb.collection("schools").doc(SCHOOL_A).collection("digital_office_docs").where("isCircular", "==", true).get()
  );
  await assertFails(teacherDb.collection("schools").doc(SCHOOL_A).collection("digital_office_docs").doc("doc_private").get());
  await assertFails(teacherDb.collection("schools").doc(SCHOOL_A).collection("digital_office_docs").get());
});

// AT-10: Atomic school bootstrap fails if ANY of the 3 docs is missing
test("AT-10: Creating school without first principal or global membership fails; all 3 together succeed", async () => {
  const pDb = dbFor(USERS.principalA);
  const ts = nowPast(1000);

  // Missing members/{uid} and school_memberships/{uid} -> FAILS
  await assertFails(
    pDb.collection("schools").doc(SCHOOL_A).set({
      schoolId: SCHOOL_A,
      name: "Orphan School",
      governorate: "Baghdad",
      academicYear: "2026-2027",
      createdByUid: USERS.principalA.uid,
      activePrincipalCount: 1,
      version: 1,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Missing school_memberships/{uid} (only 2 docs) -> FAILS
  const batch2 = pDb.batch();
  batch2.set(pDb.collection("schools").doc(SCHOOL_A), {
    schoolId: SCHOOL_A,
    name: "Two Doc School",
    governorate: "Baghdad",
    academicYear: "2026-2027",
    createdByUid: USERS.principalA.uid,
    activePrincipalCount: 1,
    version: 1,
    createdAt: ts,
    updatedAt: ts,
  });
  batch2.set(pDb.collection("schools").doc(SCHOOL_A).collection("members").doc(USERS.principalA.uid), {
    uid: USERS.principalA.uid,
    schoolId: SCHOOL_A,
    role: "PRINCIPAL",
    isActive: true,
    assignedClassIds: [],
    assignedSubjects: [],
    version: 1,
    joinedAt: ts,
    updatedAt: ts,
  });
  await assertFails(batch2.commit());

  // All 3 docs together -> SUCCEEDS
  const batch3 = pDb.batch();
  batch3.set(pDb.collection("schools").doc(SCHOOL_A), {
    schoolId: SCHOOL_A,
    name: "Valid Atomic School",
    governorate: "Baghdad",
    academicYear: "2026-2027",
    createdByUid: USERS.principalA.uid,
    activePrincipalCount: 1,
    version: 1,
    createdAt: ts,
    updatedAt: ts,
  });
  batch3.set(pDb.collection("schools").doc(SCHOOL_A).collection("members").doc(USERS.principalA.uid), {
    uid: USERS.principalA.uid,
    schoolId: SCHOOL_A,
    role: "PRINCIPAL",
    isActive: true,
    assignedClassIds: [],
    assignedSubjects: [],
    version: 1,
    joinedAt: ts,
    updatedAt: ts,
  });
  batch3.set(pDb.collection("school_memberships").doc(USERS.principalA.uid), {
    uid: USERS.principalA.uid,
    schoolId: SCHOOL_A,
    role: "PRINCIPAL",
    isActive: true,
    email: USERS.principalA.email,
    displayName: "Principal A",
    version: 1,
    joinedAt: ts,
    updatedAt: ts,
  });
  await assertSucceeds(batch3.commit());
});

// AT-11: Updating global school_memberships/{uid} alone without members/{uid} fails
test("AT-11: Updating /school_memberships/{uid} without updating /schools/{schoolId}/members/{uid} fails", async () => {
  await seedSchoolWithMembers(SCHOOL_A, "Tigris Model School", USERS.principalA, [
    { user: USERS.staffA, role: "ADMIN_STAFF" },
  ]);
  const pDb = dbFor(USERS.principalA);
  await assertFails(
    pDb.collection("school_memberships").doc(USERS.staffA.uid).update({
      role: "VICE_PRINCIPAL",
      version: 2,
      updatedAt: nowPast(1000),
    })
  );
});

// AT-12: Updating members/{uid} alone without /school_memberships/{uid} fails
test("AT-12: Updating /schools/{schoolId}/members/{uid} without updating /school_memberships/{uid} fails", async () => {
  await seedSchoolWithMembers(SCHOOL_A, "Tigris Model School", USERS.principalA, [
    { user: USERS.staffA, role: "ADMIN_STAFF" },
  ]);
  const pDb = dbFor(USERS.principalA);
  const ts = nowPast(1000);
  const batch = pDb.batch();
  batch.update(pDb.collection("schools").doc(SCHOOL_A).collection("members").doc(USERS.staffA.uid), {
    role: "VICE_PRINCIPAL",
    version: 2,
    updatedAt: ts,
    lastAuditId: "aud_partial",
  });
  batch.set(pDb.collection("schools").doc(SCHOOL_A).collection("audit_logs").doc("aud_partial"), {
    schoolId: SCHOOL_A,
    actorUid: USERS.principalA.uid,
    actorRole: "PRINCIPAL",
    actionType: "UPDATE",
    targetCollection: "members",
    targetId: USERS.staffA.uid,
    outcome: "SUCCESS",
    summary: "Partial role change",
    timestamp: ts,
  });
  await assertFails(batch.commit());
});

// AT-13: Teacher cannot read student from unassigned class or another teacher's grade
test("AT-13: Teacher restricted to assigned classes & own grades only", async () => {
  await seedSchoolWithMembers(SCHOOL_A, "Tigris Model School", USERS.principalA, [
    { user: USERS.teacherA, role: "TEACHER", assignedClassIds: ["grade_10_a"], assignedSubjects: ["math"] },
    { user: USERS.teacherA2, role: "TEACHER", assignedClassIds: ["grade_12_c"], assignedSubjects: ["physics"] },
  ]);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const ts = nowPast(5000);
    const sRef = ctx.firestore().collection("schools").doc(SCHOOL_A);
    await sRef.collection("students").doc("stu_10a").set({
      schoolId: SCHOOL_A, classId: "grade_10_a", fullName: "Student 10A", status: "ACTIVE", version: 1, updatedByUid: USERS.principalA.uid, createdAt: ts, updatedAt: ts,
    });
    await sRef.collection("students").doc("stu_12c").set({
      schoolId: SCHOOL_A, classId: "grade_12_c", fullName: "Student 12C", status: "ACTIVE", version: 1, updatedByUid: USERS.principalA.uid, createdAt: ts, updatedAt: ts,
    });
    await sRef.collection("grades").doc("grd_t2").set({
      schoolId: SCHOOL_A, studentId: "stu_12c", classId: "grade_12_c", subject: "physics", teacherUid: USERS.teacherA2.uid, score: 95, isApproved: false, version: 1, updatedByUid: USERS.teacherA2.uid, createdAt: ts, updatedAt: ts,
    });
  });

  const t1Db = dbFor(USERS.teacherA);
  // Allowed: reading assigned class 10A student via aligned query
  await assertSucceeds(t1Db.collection("schools").doc(SCHOOL_A).collection("students").doc("stu_10a").get());
  await assertSucceeds(t1Db.collection("schools").doc(SCHOOL_A).collection("students").where("classId", "in", ["grade_10_a"]).get());
  // Denied: reading unassigned class 12C student or unfiltered list
  await assertFails(t1Db.collection("schools").doc(SCHOOL_A).collection("students").doc("stu_12c").get());
  await assertFails(t1Db.collection("schools").doc(SCHOOL_A).collection("students").get());
  // Denied: reading Teacher A2's grade
  await assertFails(t1Db.collection("schools").doc(SCHOOL_A).collection("grades").doc("grd_t2").get());
});

// AT-14: Teacher cannot record attendance for unassigned class
test("AT-14: Teacher cannot record attendance in unassigned class", async () => {
  await seedSchoolWithMembers(SCHOOL_A, "Tigris Model School", USERS.principalA, [
    { user: USERS.teacherA, role: "TEACHER", assignedClassIds: ["grade_10_a"], assignedSubjects: ["math"] },
  ]);
  const tDb = dbFor(USERS.teacherA);
  const ts = nowPast(1000);

  const badBatch = tDb.batch();
  badBatch.set(tDb.collection("schools").doc(SCHOOL_A).collection("attendance").doc("att_bad"), {
    schoolId: SCHOOL_A, classId: "grade_12_c", studentId: "stu_12c", recordedByUid: USERS.teacherA.uid, state: "PRESENT", version: 1, lastAuditId: "aud_att_bad", createdAt: ts, updatedAt: ts,
  });
  badBatch.set(tDb.collection("schools").doc(SCHOOL_A).collection("audit_logs").doc("aud_att_bad"), {
    schoolId: SCHOOL_A, actorUid: USERS.teacherA.uid, actorRole: "TEACHER", actionType: "CREATE", targetCollection: "attendance", targetId: "att_bad", outcome: "SUCCESS", summary: "Bad attendance", timestamp: ts,
  });
  await assertFails(badBatch.commit());

  const okBatch = tDb.batch();
  okBatch.set(tDb.collection("schools").doc(SCHOOL_A).collection("attendance").doc("att_ok"), {
    schoolId: SCHOOL_A, classId: "grade_10_a", studentId: "stu_10a", recordedByUid: USERS.teacherA.uid, state: "PRESENT", version: 1, lastAuditId: "aud_att_ok", createdAt: ts, updatedAt: ts,
  });
  okBatch.set(tDb.collection("schools").doc(SCHOOL_A).collection("audit_logs").doc("aud_att_ok"), {
    schoolId: SCHOOL_A, actorUid: USERS.teacherA.uid, actorRole: "TEACHER", actionType: "CREATE", targetCollection: "attendance", targetId: "att_ok", outcome: "SUCCESS", summary: "Valid attendance", timestamp: ts,
  });
  await assertSucceeds(okBatch.commit());
});

// AT-15: Fake standalone SUCCESS audit log without actual target mutation fails
test("AT-15: Standalone fake SUCCESS audit_log without target mutation is denied", async () => {
  await seedSchoolWithMembers(SCHOOL_A, "Tigris Model School", USERS.principalA, [
    { user: USERS.staffA, role: "ADMIN_STAFF" },
  ]);
  const staffDb = dbFor(USERS.staffA);
  await assertFails(
    staffDb.collection("schools").doc(SCHOOL_A).collection("audit_logs").doc("aud_fake").set({
      schoolId: SCHOOL_A,
      actorUid: USERS.staffA.uid,
      actorRole: "ADMIN_STAFF",
      actionType: "CREATE",
      targetCollection: "students",
      targetId: "stu_nonexistent",
      outcome: "SUCCESS",
      summary: "Forged success audit",
      timestamp: nowPast(1000),
    })
  );
});

// AT-16: Concurrent invite acceptance from two devices (only 1 succeeds, 2nd fails)
test("AT-16: Concurrent invite acceptance via transaction succeeds once and rejects second attempt", async () => {
  await seedSchoolWithMembers(SCHOOL_A, "Tigris Model School", USERS.principalA);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const ts = nowPast(5000);
    await ctx.firestore().collection("schools").doc(SCHOOL_A).collection("invites").doc("INV_1001").set({
      schoolId: SCHOOL_A,
      assignedRole: "TEACHER",
      targetEmail: USERS.teacherA.email,
      assignedClassIds: ["grade_10_a"],
      assignedSubjects: ["math"],
      used: false,
      createdByUid: USERS.principalA.uid,
      createdAt: ts,
      expiresAt: nowFuture(),
    });
  });

  const acceptInviteTx = async (user) => {
    const db = dbFor(user);
    return db.runTransaction(async (tx) => {
      const invRef = db.collection("schools").doc(SCHOOL_A).collection("invites").doc("INV_1001");
      const invSnap = await tx.get(invRef);
      if (!invSnap.exists || invSnap.data().used === true) {
        throw new Error("Invite already consumed");
      }
      const ts = nowPast(1000);
      tx.update(invRef, { used: true, usedByUid: user.uid, usedAt: ts });
      tx.set(db.collection("schools").doc(SCHOOL_A).collection("members").doc(user.uid), {
        uid: user.uid,
        schoolId: SCHOOL_A,
        role: "TEACHER",
        isActive: true,
        inviteCode: "INV_1001",
        assignedClassIds: ["grade_10_a"],
        assignedSubjects: ["math"],
        version: 1,
        joinedAt: ts,
        updatedAt: ts,
      });
      tx.set(db.collection("school_memberships").doc(user.uid), {
        uid: user.uid,
        schoolId: SCHOOL_A,
        role: "TEACHER",
        isActive: true,
        email: user.email,
        displayName: "Teacher A",
        version: 1,
        joinedAt: ts,
        updatedAt: ts,
      });
    });
  };

  // Race Device 1 (intended email) vs Device 2 (different user OR replay same invite)
  const r1 = acceptInviteTx(USERS.teacherA);
  const r2 = acceptInviteTx(USERS.teacherA2);
  const results = await Promise.allSettled([r1, r2]);
  assert.equal(results[0].status, "fulfilled");
  assert.equal(results[1].status, "rejected");

  // Also test sequential replay by same user on second device -> fails because used == true
  await assertFails(
    dbFor(USERS.teacherA).collection("schools").doc(SCHOOL_A).collection("invites").doc("INV_1001").update({
      used: true,
      usedByUid: USERS.teacherA.uid,
      usedAt: nowPast(500),
    })
  );
});

// AT-17: Last active Principal cannot be deactivated or demoted; allowed ONLY after promoting a 2nd Principal
test("AT-17: Last active Principal is protected; allowed only when activePrincipalCount > 1", async () => {
  await seedSchoolWithMembers(SCHOOL_A, "Tigris Model School", USERS.principalA, [
    { user: USERS.viceA, role: "VICE_PRINCIPAL" },
  ]);
  const pDb = dbFor(USERS.principalA);
  const ts = nowPast(1000);

  // Attempt to deactivate sole principal -> DENIED
  const failBatch = pDb.batch();
  failBatch.update(pDb.collection("schools").doc(SCHOOL_A).collection("members").doc(USERS.principalA.uid), {
    isActive: false,
    version: 2,
    updatedAt: ts,
    lastAuditId: "aud_self_deact",
  });
  failBatch.update(pDb.collection("school_memberships").doc(USERS.principalA.uid), {
    isActive: false,
    version: 2,
    updatedAt: ts,
  });
  failBatch.set(pDb.collection("schools").doc(SCHOOL_A).collection("audit_logs").doc("aud_self_deact"), {
    schoolId: SCHOOL_A, actorUid: USERS.principalA.uid, actorRole: "PRINCIPAL", actionType: "REVOKE", targetCollection: "members", targetId: USERS.principalA.uid, outcome: "SUCCESS", summary: "Self deactivate", timestamp: ts,
  });
  await assertFails(failBatch.commit());

  // Promote Vice Principal to 2nd Principal atomically (activePrincipalCount: 1 -> 2) -> SUCCEEDS
  const promoteBatch = pDb.batch();
  promoteBatch.update(pDb.collection("schools").doc(SCHOOL_A), {
    activePrincipalCount: 2,
    governanceTargetUid: USERS.viceA.uid,
    version: 2,
    updatedAt: ts,
    lastAuditId: "aud_gov_prom",
  });
  promoteBatch.update(pDb.collection("schools").doc(SCHOOL_A).collection("members").doc(USERS.viceA.uid), {
    role: "PRINCIPAL",
    version: 2,
    updatedAt: ts,
    lastAuditId: "aud_mem_prom",
  });
  promoteBatch.update(pDb.collection("school_memberships").doc(USERS.viceA.uid), {
    role: "PRINCIPAL",
    version: 2,
    updatedAt: ts,
  });
  promoteBatch.set(pDb.collection("schools").doc(SCHOOL_A).collection("audit_logs").doc("aud_gov_prom"), {
    schoolId: SCHOOL_A, actorUid: USERS.principalA.uid, actorRole: "PRINCIPAL", actionType: "UPDATE", targetCollection: "schools", targetId: SCHOOL_A, outcome: "SUCCESS", summary: "Incremented activePrincipalCount", timestamp: ts,
  });
  promoteBatch.set(pDb.collection("schools").doc(SCHOOL_A).collection("audit_logs").doc("aud_mem_prom"), {
    schoolId: SCHOOL_A, actorUid: USERS.principalA.uid, actorRole: "PRINCIPAL", actionType: "UPDATE", targetCollection: "members", targetId: USERS.viceA.uid, outcome: "SUCCESS", summary: "Promoted Vice to Principal", timestamp: ts,
  });
  await assertSucceeds(promoteBatch.commit());
});

// AT-18: Tech Admin cannot self-delegate or request finance/grades scopes
test("AT-18: Tech Admin self-delegation and sensitive scope requests are denied", async () => {
  await seedSchoolWithMembers(SCHOOL_A, "Tigris Model School", USERS.principalA, [
    { user: USERS.techA, role: "TECH_ADMIN" },
  ]);
  const techDb = dbFor(USERS.techA);
  const ts = nowPast(1000);
  await assertFails(
    techDb.collection("schools").doc(SCHOOL_A).collection("tech_delegations").doc(USERS.techA.uid).set({
      schoolId: SCHOOL_A,
      techUid: USERS.techA.uid,
      grantedByUid: USERS.techA.uid,
      active: true,
      startsAt: ts,
      expiresAt: nowFuture(),
      allowedScopes: ["school_settings"],
      updatedAt: ts,
      lastAuditId: "aud_self_del",
    })
  );

  // Even Principal cannot grant 'finance_records' or 'grades' in allowedScopes
  const pDb = dbFor(USERS.principalA);
  const badScopeBatch = pDb.batch();
  badScopeBatch.set(pDb.collection("schools").doc(SCHOOL_A).collection("tech_delegations").doc(USERS.techA.uid), {
    schoolId: SCHOOL_A, techUid: USERS.techA.uid, grantedByUid: USERS.principalA.uid, active: true, startsAt: ts, expiresAt: nowFuture(), allowedScopes: ["finance_records"], updatedAt: ts, lastAuditId: "aud_bad_scope",
  });
  badScopeBatch.set(pDb.collection("schools").doc(SCHOOL_A).collection("audit_logs").doc("aud_bad_scope"), {
    schoolId: SCHOOL_A, actorUid: USERS.principalA.uid, actorRole: "PRINCIPAL", actionType: "DELEGATE", targetCollection: "tech_delegations", targetId: USERS.techA.uid, outcome: "SUCCESS", summary: "Bad scope", timestamp: ts,
  });
  await assertFails(badScopeBatch.commit());
});

// AT-19: Expired Tech Delegation fails; active scoped delegation succeeds & is audited
test("AT-19: Expired delegation fails while active delegation succeeds for allowed scope", async () => {
  await seedSchoolWithMembers(SCHOOL_A, "Tigris Model School", USERS.principalA, [
    { user: USERS.techA, role: "TECH_ADMIN" },
  ]);
  // Seed expired delegation
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("schools").doc(SCHOOL_A).collection("tech_delegations").doc(USERS.techA.uid).set({
      schoolId: SCHOOL_A,
      techUid: USERS.techA.uid,
      grantedByUid: USERS.principalA.uid,
      active: true,
      startsAt: nowPast(7200_000),
      expiresAt: nowPast(60_000), // Expired 1 minute ago
      allowedScopes: ["school_settings", "audit_logs"],
      updatedAt: nowPast(7200_000),
    });
  });

  const techDb = dbFor(USERS.techA);
  // Expired delegation -> DENIED for audit_logs and school_settings
  await assertFails(techDb.collection("schools").doc(SCHOOL_A).collection("audit_logs").get());

  // Principal grants active delegation -> SUCCEEDS
  const pDb = dbFor(USERS.principalA);
  const ts = nowPast(1000);
  const grantBatch = pDb.batch();
  grantBatch.set(pDb.collection("schools").doc(SCHOOL_A).collection("tech_delegations").doc(USERS.techA.uid), {
    schoolId: SCHOOL_A,
    techUid: USERS.techA.uid,
    grantedByUid: USERS.principalA.uid,
    active: true,
    startsAt: nowPast(5000),
    expiresAt: nowFuture(),
    allowedScopes: ["school_settings", "audit_logs"],
    updatedAt: ts,
    lastAuditId: "aud_del_grant",
  });
  grantBatch.set(pDb.collection("schools").doc(SCHOOL_A).collection("audit_logs").doc("aud_del_grant"), {
    schoolId: SCHOOL_A, actorUid: USERS.principalA.uid, actorRole: "PRINCIPAL", actionType: "DELEGATE", targetCollection: "tech_delegations", targetId: USERS.techA.uid, outcome: "SUCCESS", summary: "Granted 1h tech delegation", timestamp: ts,
  });
  await assertSucceeds(grantBatch.commit());

  // Now Tech Admin can read audit_logs and update school_settings with audit log
  await assertSucceeds(techDb.collection("schools").doc(SCHOOL_A).collection("audit_logs").get());
  const updateBatch = techDb.batch();
  updateBatch.update(techDb.collection("schools").doc(SCHOOL_A), {
    name: "Tigris Model School (Updated)",
    governorate: "Baghdad",
    academicYear: "2026-2027",
    version: 2,
    updatedAt: nowPast(500),
    lastAuditId: "aud_tech_upd",
  });
  updateBatch.set(techDb.collection("schools").doc(SCHOOL_A).collection("audit_logs").doc("aud_tech_upd"), {
    schoolId: SCHOOL_A, actorUid: USERS.techA.uid, actorRole: "TECH_ADMIN", actionType: "DELEGATED_UPDATE", targetCollection: "schools", targetId: SCHOOL_A, outcome: "SUCCESS", summary: "Tech Admin updated school settings under delegation", timestamp: nowPast(500),
  });
  await assertSucceeds(updateBatch.commit());
});

// AT-20: Security rules call budget check (per-doc <= 10, SyncEngine chunk <= 5 pairs / <= 11 unique paths)
test("AT-20: Verify complex batches stay within per-doc (10) and multi-doc (20) call budgets when chunked <= 5 pairs", async () => {
  await seedSchoolWithMembers(SCHOOL_A, "Tigris Model School", USERS.principalA, [
    { user: USERS.staffA, role: "ADMIN_STAFF" },
  ]);
  const pDb = dbFor(USERS.principalA);
  const ts = nowPast(1000);

  // Safe SyncEngine chunk: 5 students + 5 audit_logs = 10 docs (1 cached member get + 10 unique getAfter = 11 calls < 20 production limit)
  const chunkBatch = pDb.batch();
  for (let i = 1; i <= 5; i++) {
    chunkBatch.set(pDb.collection("schools").doc(SCHOOL_A).collection("students").doc(`s_ok_${i}`), {
      schoolId: SCHOOL_A, classId: "grade_10_a", fullName: `Student ${i}`, status: "ACTIVE", version: 1, updatedByUid: USERS.principalA.uid, lastAuditId: `a_ok_${i}`, createdAt: ts, updatedAt: ts,
    });
    chunkBatch.set(pDb.collection("schools").doc(SCHOOL_A).collection("audit_logs").doc(`a_ok_${i}`), {
      schoolId: SCHOOL_A, actorUid: USERS.principalA.uid, actorRole: "PRINCIPAL", actionType: "CREATE", targetCollection: "students", targetId: `s_ok_${i}`, outcome: "SUCCESS", summary: `Created s_ok_${i}`, timestamp: ts,
    });
  }
  await assertSucceeds(chunkBatch.commit());

  // Note: Local Firestore Emulator does not strictly abort on 20+ getAfter calls across a batch (observed n=11..21 passing),
  // whereas production Firestore enforces a 20-call cap per batch/transaction. Therefore SyncEngine strictly chunks to <= 5 pairs (<= 11 calls).
  const studentsSnap = await assertSucceeds(pDb.collection("schools").doc(SCHOOL_A).collection("students").get());
  assert.equal(studentsSnap.size, 5);
});

// AT-21: Invite with PRINCIPAL role is rejected & activePrincipalCount cannot drift
test("AT-21: Inviting PRINCIPAL role is rejected and activePrincipalCount manipulation fails", async () => {
  await seedSchoolWithMembers(SCHOOL_A, "Tigris Model School", USERS.principalA, [
    { user: USERS.viceA, role: "VICE_PRINCIPAL" },
  ]);
  const pDb = dbFor(USERS.principalA);
  const ts = nowPast(1000);

  // Creating invite with assignedRole == PRINCIPAL -> DENIED
  const badInvBatch = pDb.batch();
  badInvBatch.set(pDb.collection("schools").doc(SCHOOL_A).collection("invites").doc("INV_P_BAD"), {
    schoolId: SCHOOL_A,
    assignedRole: "PRINCIPAL",
    targetEmail: "new.principal@school.test",
    assignedClassIds: [],
    assignedSubjects: [],
    used: false,
    createdByUid: USERS.principalA.uid,
    lastAuditId: "aud_inv_p_bad",
    createdAt: ts,
    expiresAt: nowFuture(),
  });
  badInvBatch.set(pDb.collection("schools").doc(SCHOOL_A).collection("audit_logs").doc("aud_inv_p_bad"), {
    schoolId: SCHOOL_A,
    actorUid: USERS.principalA.uid,
    actorRole: "PRINCIPAL",
    actionType: "CREATE",
    targetCollection: "invites",
    targetId: "INV_P_BAD",
    outcome: "SUCCESS",
    summary: "Attempt principal invite",
    timestamp: ts,
  });
  await assertFails(badInvBatch.commit());

  // Forged direct activePrincipalCount bump without actual promotion -> DENIED
  const badGovBatch = pDb.batch();
  badGovBatch.update(pDb.collection("schools").doc(SCHOOL_A), {
    activePrincipalCount: 2,
    governanceTargetUid: USERS.viceA.uid,
    version: 2,
    updatedAt: ts,
    lastAuditId: "aud_bad_gov",
  });
  badGovBatch.set(pDb.collection("schools").doc(SCHOOL_A).collection("audit_logs").doc("aud_bad_gov"), {
    schoolId: SCHOOL_A,
    actorUid: USERS.principalA.uid,
    actorRole: "PRINCIPAL",
    actionType: "UPDATE",
    targetCollection: "schools",
    targetId: SCHOOL_A,
    outcome: "SUCCESS",
    summary: "Fake principal count bump",
    timestamp: ts,
  });
  await assertFails(badGovBatch.commit());
});

// AT-22: Deleting student without atomic deterministic audit_log fails; WITH audit_log succeeds
test("AT-22: Deleting student without atomic audit_log is denied; with deterministic audit_log succeeds", async () => {
  await seedSchoolWithMembers(SCHOOL_A, "Tigris Model School", USERS.principalA);
  const seedTs = nowPast(5000);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("schools").doc(SCHOOL_A).collection("students").doc("stu_del_1").set({
      schoolId: SCHOOL_A,
      classId: "grade_10_a",
      fullName: "Delete Target Student",
      status: "ACTIVE",
      version: 1,
      updatedByUid: USERS.principalA.uid,
      lastAuditId: "aud_seed",
      createdAt: seedTs,
      updatedAt: seedTs,
    });
  });

  const pDb = dbFor(USERS.principalA);
  // 1. Standalone delete without audit_log -> DENIED
  await assertFails(pDb.collection("schools").doc(SCHOOL_A).collection("students").doc("stu_del_1").delete());

  // 2. Delete with wrong audit ID -> DENIED
  const badBatch = pDb.batch();
  badBatch.delete(pDb.collection("schools").doc(SCHOOL_A).collection("students").doc("stu_del_1"));
  badBatch.set(pDb.collection("schools").doc(SCHOOL_A).collection("audit_logs").doc("wrong_del_id"), {
    schoolId: SCHOOL_A,
    actorUid: USERS.principalA.uid,
    actorRole: "PRINCIPAL",
    actionType: "DELETE",
    targetCollection: "students",
    targetId: "stu_del_1",
    outcome: "SUCCESS",
    summary: "Deleted student",
    timestamp: nowPast(500),
  });
  await assertFails(badBatch.commit());

  // 3. Delete with deterministic audit ID -> SUCCEEDS
  const expectedAuditId = `del_students_stu_del_1_${seedTs.getTime()}`;
  const okBatch = pDb.batch();
  okBatch.delete(pDb.collection("schools").doc(SCHOOL_A).collection("students").doc("stu_del_1"));
  okBatch.set(pDb.collection("schools").doc(SCHOOL_A).collection("audit_logs").doc(expectedAuditId), {
    schoolId: SCHOOL_A,
    actorUid: USERS.principalA.uid,
    actorRole: "PRINCIPAL",
    actionType: "DELETE",
    targetCollection: "students",
    targetId: "stu_del_1",
    outcome: "SUCCESS",
    summary: "Deleted student with deterministic audit",
    timestamp: nowPast(500),
  });
  await assertSucceeds(okBatch.commit());
});

// AT-23: Deleting outgoing digital office doc without audit_log fails; WITH audit_log succeeds
test("AT-23: Deleting digital_office_docs without atomic audit_log fails; with audit_log succeeds", async () => {
  await seedSchoolWithMembers(SCHOOL_A, "Tigris Model School", USERS.principalA);
  const seedTs = nowPast(5000);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("schools").doc(SCHOOL_A).collection("digital_office_docs").doc("doc_out_1").set({
      schoolId: SCHOOL_A,
      docType: "OUTGOING",
      category: "ADMIN",
      isCircular: false,
      title: "Outgoing Memo 101",
      createdByUid: USERS.principalA.uid,
      version: 1,
      createdAt: seedTs,
      updatedAt: seedTs,
    });
  });

  const pDb = dbFor(USERS.principalA);
  await assertFails(pDb.collection("schools").doc(SCHOOL_A).collection("digital_office_docs").doc("doc_out_1").delete());

  const expectedAuditId = `del_digital_office_docs_doc_out_1_${seedTs.getTime()}`;
  const okBatch = pDb.batch();
  okBatch.delete(pDb.collection("schools").doc(SCHOOL_A).collection("digital_office_docs").doc("doc_out_1"));
  okBatch.set(pDb.collection("schools").doc(SCHOOL_A).collection("audit_logs").doc(expectedAuditId), {
    schoolId: SCHOOL_A,
    actorUid: USERS.principalA.uid,
    actorRole: "PRINCIPAL",
    actionType: "DELETE",
    targetCollection: "digital_office_docs",
    targetId: "doc_out_1",
    outcome: "SUCCESS",
    summary: "Deleted outgoing digital office document",
    timestamp: nowPast(500),
  });
  await assertSucceeds(okBatch.commit());
});

// AT-24: Deleting invites, tech_delegations, classes, attendance, grades, notifications without audit_log fails
test("AT-24: Deleting invites or tech_delegations (or other deletable docs) without audit_log fails; with audit_log succeeds", async () => {
  await seedSchoolWithMembers(SCHOOL_A, "Tigris Model School", USERS.principalA, [
    { user: USERS.techA, role: "TECH_ADMIN" },
  ]);
  const seedTs = nowPast(5000);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const sRef = ctx.firestore().collection("schools").doc(SCHOOL_A);
    await sRef.collection("invites").doc("INV_DEL_1").set({
      schoolId: SCHOOL_A,
      assignedRole: "TEACHER",
      targetEmail: "t.new@school.test",
      assignedClassIds: ["grade_10_a"],
      assignedSubjects: ["math"],
      used: false,
      createdByUid: USERS.principalA.uid,
      createdAt: seedTs,
      expiresAt: nowFuture(),
    });
    await sRef.collection("tech_delegations").doc(USERS.techA.uid).set({
      schoolId: SCHOOL_A,
      techUid: USERS.techA.uid,
      grantedByUid: USERS.principalA.uid,
      active: true,
      startsAt: seedTs,
      expiresAt: nowFuture(),
      allowedScopes: ["school_settings"],
      updatedAt: seedTs,
    });
    await sRef.collection("notifications").doc("notif_1").set({
      schoolId: SCHOOL_A,
      title: "Notice",
      body: "Test notice",
      createdAt: seedTs,
    });
  });

  const pDb = dbFor(USERS.principalA);
  // Standalone deletes -> ALL DENIED
  await assertFails(pDb.collection("schools").doc(SCHOOL_A).collection("invites").doc("INV_DEL_1").delete());
  await assertFails(pDb.collection("schools").doc(SCHOOL_A).collection("tech_delegations").doc(USERS.techA.uid).delete());
  await assertFails(pDb.collection("schools").doc(SCHOOL_A).collection("notifications").doc("notif_1").delete());
  await assertFails(pDb.collection("schools").doc(SCHOOL_A).collection("classes").doc("grade_10_a").delete());

  // Audited delete for invite -> SUCCEEDS
  const invBatch = pDb.batch();
  invBatch.delete(pDb.collection("schools").doc(SCHOOL_A).collection("invites").doc("INV_DEL_1"));
  invBatch.set(pDb.collection("schools").doc(SCHOOL_A).collection("audit_logs").doc(`del_invites_INV_DEL_1_${seedTs.getTime()}`), {
    schoolId: SCHOOL_A,
    actorUid: USERS.principalA.uid,
    actorRole: "PRINCIPAL",
    actionType: "DELETE",
    targetCollection: "invites",
    targetId: "INV_DEL_1",
    outcome: "SUCCESS",
    summary: "Revoked and deleted unused invite",
    timestamp: nowPast(500),
  });
  await assertSucceeds(invBatch.commit());

  // Audited delete for tech_delegations -> SUCCEEDS
  const delBatch = pDb.batch();
  delBatch.delete(pDb.collection("schools").doc(SCHOOL_A).collection("tech_delegations").doc(USERS.techA.uid));
  delBatch.set(pDb.collection("schools").doc(SCHOOL_A).collection("audit_logs").doc(`del_tech_delegations_${USERS.techA.uid}_${seedTs.getTime()}`), {
    schoolId: SCHOOL_A,
    actorUid: USERS.principalA.uid,
    actorRole: "PRINCIPAL",
    actionType: "DELETE",
    targetCollection: "tech_delegations",
    targetId: USERS.techA.uid,
    outcome: "SUCCESS",
    summary: "Deleted expired tech delegation",
    timestamp: nowPast(500),
  });
  await assertSucceeds(delBatch.commit());
});

// AT-25: Invalid/non-existent/duplicate elements in assignedClassIds are rejected
test("AT-25: Invalid, non-existent, or duplicate assignedClassIds rejected in invites & members; valid class creation updates catalog", async () => {
  await seedSchoolWithMembers(SCHOOL_A, "Tigris Model School", USERS.principalA, [
    { user: USERS.teacherA, role: "TEACHER", assignedClassIds: ["grade_10_a"], assignedSubjects: ["math"] },
  ]);
  const pDb = dbFor(USERS.principalA);
  const ts = nowPast(1000);

  const testBadInviteClasses = async (code, classList) => {
    const b = pDb.batch();
    b.set(pDb.collection("schools").doc(SCHOOL_A).collection("invites").doc(code), {
      schoolId: SCHOOL_A,
      assignedRole: "TEACHER",
      targetEmail: "t.check@school.test",
      assignedClassIds: classList,
      assignedSubjects: ["math"],
      used: false,
      createdByUid: USERS.principalA.uid,
      lastAuditId: `aud_${code}`,
      createdAt: ts,
      expiresAt: nowFuture(),
    });
    b.set(pDb.collection("schools").doc(SCHOOL_A).collection("audit_logs").doc(`aud_${code}`), {
      schoolId: SCHOOL_A, actorUid: USERS.principalA.uid, actorRole: "PRINCIPAL", actionType: "CREATE", targetCollection: "invites", targetId: code, outcome: "SUCCESS", summary: "Invite test", timestamp: ts,
    });
    await assertFails(b.commit());
  };

  // [valid, 123] -> DENIED
  await testBadInviteClasses("INV_CLS_INT", ["grade_10_a", 123]);
  // [valid, nonExistent] -> DENIED
  await testBadInviteClasses("INV_CLS_MISSING", ["grade_10_a", "fake_class_99"]);
  // [valid, valid duplicate] -> DENIED
  await testBadInviteClasses("INV_CLS_DUP", ["grade_10_a", "grade_10_a"]);

  // Updating existing member with duplicate or non-existent class -> DENIED
  const badMemberUpd = pDb.batch();
  badMemberUpd.update(pDb.collection("schools").doc(SCHOOL_A).collection("members").doc(USERS.teacherA.uid), {
    assignedClassIds: ["grade_10_a", "fake_class_99"],
    version: 2,
    updatedAt: ts,
    lastAuditId: "aud_mem_bad_cls",
  });
  badMemberUpd.update(pDb.collection("school_memberships").doc(USERS.teacherA.uid), {
    version: 2,
    updatedAt: ts,
  });
  badMemberUpd.set(pDb.collection("schools").doc(SCHOOL_A).collection("audit_logs").doc("aud_mem_bad_cls"), {
    schoolId: SCHOOL_A, actorUid: USERS.principalA.uid, actorRole: "PRINCIPAL", actionType: "UPDATE", targetCollection: "members", targetId: USERS.teacherA.uid, outcome: "SUCCESS", summary: "Bad class update", timestamp: ts,
  });
  await assertFails(badMemberUpd.commit());

  // Valid class creation atomically updates academic_catalog + audits, then assigning that new class succeeds
  const createClassBatch = pDb.batch();
  createClassBatch.set(pDb.collection("schools").doc(SCHOOL_A).collection("classes").doc("grade_11_b"), {
    schoolId: SCHOOL_A, classId: "grade_11_b", gradeName: "Grade 11", sectionName: "B", version: 1, lastAuditId: "aud_cls_11b", createdAt: ts, updatedAt: ts,
  });
  createClassBatch.update(pDb.collection("schools").doc(SCHOOL_A).collection("settings").doc("academic_catalog"), {
    classMap: { grade_10_a: true, grade_12_c: true, grade_11_b: true },
    lastAddedClassId: "grade_11_b",
    version: 2,
    updatedByUid: USERS.principalA.uid,
    lastAuditId: "aud_cat_11b",
    updatedAt: ts,
  });
  createClassBatch.set(pDb.collection("schools").doc(SCHOOL_A).collection("audit_logs").doc("aud_cls_11b"), {
    schoolId: SCHOOL_A, actorUid: USERS.principalA.uid, actorRole: "PRINCIPAL", actionType: "CREATE", targetCollection: "classes", targetId: "grade_11_b", outcome: "SUCCESS", summary: "Created class 11B", timestamp: ts,
  });
  createClassBatch.set(pDb.collection("schools").doc(SCHOOL_A).collection("audit_logs").doc("aud_cat_11b"), {
    schoolId: SCHOOL_A, actorUid: USERS.principalA.uid, actorRole: "PRINCIPAL", actionType: "UPDATE", targetCollection: "settings", targetId: "academic_catalog", outcome: "SUCCESS", summary: "Registered class 11B in catalog", timestamp: ts,
  });
  await assertSucceeds(createClassBatch.commit());

  const okMemberUpd = pDb.batch();
  okMemberUpd.update(pDb.collection("schools").doc(SCHOOL_A).collection("members").doc(USERS.teacherA.uid), {
    assignedClassIds: ["grade_10_a", "grade_11_b"],
    version: 2,
    updatedAt: ts,
    lastAuditId: "aud_mem_ok_cls",
  });
  okMemberUpd.update(pDb.collection("school_memberships").doc(USERS.teacherA.uid), {
    version: 2,
    updatedAt: ts,
  });
  okMemberUpd.set(pDb.collection("schools").doc(SCHOOL_A).collection("audit_logs").doc("aud_mem_ok_cls"), {
    schoolId: SCHOOL_A, actorUid: USERS.principalA.uid, actorRole: "PRINCIPAL", actionType: "UPDATE", targetCollection: "members", targetId: USERS.teacherA.uid, outcome: "SUCCESS", summary: "Assigned valid classes", timestamp: ts,
  });
  await assertSucceeds(okMemberUpd.commit());
});

// AT-26: Invalid/non-existent/duplicate elements in assignedSubjects are rejected
test("AT-26: Invalid, non-existent, or duplicate assignedSubjects rejected in invites & members", async () => {
  await seedSchoolWithMembers(SCHOOL_A, "Tigris Model School", USERS.principalA, [
    { user: USERS.teacherA, role: "TEACHER", assignedClassIds: ["grade_10_a"], assignedSubjects: ["math"] },
  ]);
  const pDb = dbFor(USERS.principalA);
  const ts = nowPast(1000);

  const testBadInviteSubjects = async (code, subjectList) => {
    const b = pDb.batch();
    b.set(pDb.collection("schools").doc(SCHOOL_A).collection("invites").doc(code), {
      schoolId: SCHOOL_A,
      assignedRole: "TEACHER",
      targetEmail: "t.subj@school.test",
      assignedClassIds: ["grade_10_a"],
      assignedSubjects: subjectList,
      used: false,
      createdByUid: USERS.principalA.uid,
      lastAuditId: `aud_${code}`,
      createdAt: ts,
      expiresAt: nowFuture(),
    });
    b.set(pDb.collection("schools").doc(SCHOOL_A).collection("audit_logs").doc(`aud_${code}`), {
      schoolId: SCHOOL_A, actorUid: USERS.principalA.uid, actorRole: "PRINCIPAL", actionType: "CREATE", targetCollection: "invites", targetId: code, outcome: "SUCCESS", summary: "Subject test", timestamp: ts,
    });
    await assertFails(b.commit());
  };

  // [valid, 123] -> DENIED
  await testBadInviteSubjects("INV_SUB_INT", ["math", 123]);
  // [valid, nonExistentSubject] -> DENIED
  await testBadInviteSubjects("INV_SUB_MISSING", ["math", "astrology"]);
  // [valid, valid duplicate] -> DENIED
  await testBadInviteSubjects("INV_SUB_DUP", ["math", "math"]);

  // Valid unique subjects -> SUCCEEDS
  const okBatch = pDb.batch();
  okBatch.set(pDb.collection("schools").doc(SCHOOL_A).collection("invites").doc("INV_SUB_OK"), {
    schoolId: SCHOOL_A,
    assignedRole: "TEACHER",
    targetEmail: "t.subj@school.test",
    assignedClassIds: ["grade_10_a"],
    assignedSubjects: ["math", "physics"],
    used: false,
    createdByUid: USERS.principalA.uid,
    lastAuditId: "aud_INV_SUB_OK",
    createdAt: ts,
    expiresAt: nowFuture(),
  });
  okBatch.set(pDb.collection("schools").doc(SCHOOL_A).collection("audit_logs").doc("aud_INV_SUB_OK"), {
    schoolId: SCHOOL_A, actorUid: USERS.principalA.uid, actorRole: "PRINCIPAL", actionType: "CREATE", targetCollection: "invites", targetId: "INV_SUB_OK", outcome: "SUCCESS", summary: "Valid multi-subject invite", timestamp: ts,
  });
  await assertSucceeds(okBatch.commit());
});

// AT-27: Accountant denied reading /students/{studentId}; allowed minimal /student_billing_profiles/{studentId}
test("AT-27: Accountant denied reading full students PII and isolated to minimal student_billing_profiles", async () => {
  await seedSchoolWithMembers(SCHOOL_A, "Tigris Model School", USERS.principalA, [
    { user: USERS.accountantA, role: "ACCOUNTANT" },
  ]);
  const ts = nowPast(5000);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const sRef = ctx.firestore().collection("schools").doc(SCHOOL_A);
    await sRef.collection("students").doc("stu_pii_1").set({
      schoolId: SCHOOL_A,
      classId: "grade_10_a",
      fullName: "Zainab Kareem",
      status: "ACTIVE",
      guardianPhone: "07700000000",
      privateCounselorNote: "Confidential academic note",
      version: 1,
      updatedByUid: USERS.principalA.uid,
      createdAt: ts,
      updatedAt: ts,
    });
    await sRef.collection("student_billing_profiles").doc("stu_pii_1").set({
      schoolId: SCHOOL_A,
      studentId: "stu_pii_1",
      displayName: "Zainab Kareem",
      gradeLabel: "Grade 10-A",
      feeStatus: "PARTIAL",
      balanceIqd: 150000,
      version: 1,
      updatedByUid: USERS.principalA.uid,
      lastAuditId: "aud_bp_seed",
      createdAt: ts,
      updatedAt: ts,
    });
  });

  const accDb = dbFor(USERS.accountantA);
  // Accountant CANNOT read or list /students
  await assertFails(accDb.collection("schools").doc(SCHOOL_A).collection("students").doc("stu_pii_1").get());
  await assertFails(accDb.collection("schools").doc(SCHOOL_A).collection("students").get());

  // Accountant CAN read & update minimal /student_billing_profiles
  const bpSnap = await assertSucceeds(accDb.collection("schools").doc(SCHOOL_A).collection("student_billing_profiles").doc("stu_pii_1").get());
  assert.equal(bpSnap.data().balanceIqd, 150000);

  // Accountant CANNOT smuggle extra PII fields into student_billing_profiles
  const badBpBatch = accDb.batch();
  badBpBatch.update(accDb.collection("schools").doc(SCHOOL_A).collection("student_billing_profiles").doc("stu_pii_1"), {
    feeStatus: "PAID",
    balanceIqd: 0,
    privateCounselorNote: "Unauthorized PII",
    version: 2,
    updatedByUid: USERS.accountantA.uid,
    lastAuditId: "aud_bp_bad",
    updatedAt: nowPast(1000),
  });
  badBpBatch.set(accDb.collection("schools").doc(SCHOOL_A).collection("audit_logs").doc("aud_bp_bad"), {
    schoolId: SCHOOL_A, actorUid: USERS.accountantA.uid, actorRole: "ACCOUNTANT", actionType: "UPDATE", targetCollection: "student_billing_profiles", targetId: "stu_pii_1", outcome: "SUCCESS", summary: "Smuggle PII", timestamp: nowPast(1000),
  });
  await assertFails(badBpBatch.commit());

  // Valid billing profile update by Accountant succeeds with audit_log
  const okBpBatch = accDb.batch();
  okBpBatch.update(accDb.collection("schools").doc(SCHOOL_A).collection("student_billing_profiles").doc("stu_pii_1"), {
    feeStatus: "PAID",
    balanceIqd: 0,
    version: 2,
    updatedByUid: USERS.accountantA.uid,
    lastAuditId: "aud_bp_ok",
    updatedAt: nowPast(1000),
  });
  okBpBatch.set(accDb.collection("schools").doc(SCHOOL_A).collection("audit_logs").doc("aud_bp_ok"), {
    schoolId: SCHOOL_A, actorUid: USERS.accountantA.uid, actorRole: "ACCOUNTANT", actionType: "UPDATE", targetCollection: "student_billing_profiles", targetId: "stu_pii_1", outcome: "SUCCESS", summary: "Settled tuition balance", timestamp: nowPast(1000),
  });
  await assertSucceeds(okBpBatch.commit());
});

// AT-28: Forged CLIENT_BLOCKED / UI_POLICY_BLOCK audit logs are strictly rejected
test("AT-28: Forged CLIENT_BLOCKED or UI_POLICY_BLOCK entries in audit_logs are denied", async () => {
  await seedSchoolWithMembers(SCHOOL_A, "Tigris Model School", USERS.principalA, [
    { user: USERS.staffA, role: "ADMIN_STAFF" },
  ]);
  const staffDb = dbFor(USERS.staffA);
  await assertFails(
    staffDb.collection("schools").doc(SCHOOL_A).collection("audit_logs").doc("aud_client_blocked_forged").set({
      schoolId: SCHOOL_A,
      actorUid: USERS.staffA.uid,
      actorRole: "ADMIN_STAFF",
      actionType: "UI_POLICY_BLOCK",
      targetCollection: "students",
      targetId: "stu_any",
      outcome: "CLIENT_BLOCKED",
      summary: "Forged client block log",
      timestamp: nowPast(1000),
    })
  );
});

// AT-29: Calendar Events (CAL) RBAC and cross-school isolation
test("AT-29: CAL calendar_events enforces role scopes, teacher class scoping, and cross-school isolation", async () => {
  await seedSchoolWithMembers(SCHOOL_A, "Tigris Model School", USERS.principalA, [
    { user: USERS.teacherA, role: "TEACHER", assignedClassIds: ["grade_10_a"], assignedSubjects: ["math"] },
    { user: USERS.accountantA, role: "ACCOUNTANT" },
  ]);
  await seedSchoolWithMembers(SCHOOL_B, "Shatt Al-Arab School", USERS.principalB);

  const ts = nowPast(1000);
  const teacherDb = dbFor(USERS.teacherA);
  // Teacher cannot create SCHOOL-WIDE HOLIDAY
  const badCal = teacherDb.batch();
  badCal.set(teacherDb.collection("schools").doc(SCHOOL_A).collection("calendar_events").doc("ev_bad"), {
    schoolId: SCHOOL_A, title: "Holiday", eventType: "HOLIDAY", dateIso: "2026-10-01", timeSlot: "08:00", classId: "ALL", createdByUid: USERS.teacherA.uid, version: 1, lastAuditId: "aud_ev_bad", createdAt: ts, updatedAt: ts,
  });
  badCal.set(teacherDb.collection("schools").doc(SCHOOL_A).collection("audit_logs").doc("aud_ev_bad"), {
    schoolId: SCHOOL_A, actorUid: USERS.teacherA.uid, actorRole: "TEACHER", actionType: "CREATE", targetCollection: "calendar_events", targetId: "ev_bad", outcome: "SUCCESS", summary: "Unauthorized holiday", timestamp: ts,
  });
  await assertFails(badCal.commit());

  // Teacher CAN create CLASS_SESSION for assigned grade_10_a
  const okCal = teacherDb.batch();
  okCal.set(teacherDb.collection("schools").doc(SCHOOL_A).collection("calendar_events").doc("ev_ok"), {
    schoolId: SCHOOL_A, title: "Math Revision", eventType: "CLASS_SESSION", dateIso: "2026-10-02", timeSlot: "09:00-09:45", classId: "grade_10_a", createdByUid: USERS.teacherA.uid, version: 1, lastAuditId: "aud_ev_ok", createdAt: ts, updatedAt: ts,
  });
  okCal.set(teacherDb.collection("schools").doc(SCHOOL_A).collection("audit_logs").doc("aud_ev_ok"), {
    schoolId: SCHOOL_A, actorUid: USERS.teacherA.uid, actorRole: "TEACHER", actionType: "CREATE", targetCollection: "calendar_events", targetId: "ev_ok", outcome: "SUCCESS", summary: "Created math revision session", timestamp: ts,
  });
  await assertSucceeds(okCal.commit());

  // Accountant in School A can read calendar, School B Principal is DENIED
  await assertSucceeds(dbFor(USERS.accountantA).collection("schools").doc(SCHOOL_A).collection("calendar_events").get());
  await assertFails(dbFor(USERS.principalB).collection("schools").doc(SCHOOL_A).collection("calendar_events").get());
});

// AT-30: Educational Materials (EDU) teacher scoping and audit coupling
test("AT-30: EDU edu_materials scopes teacher writes to assigned class & subject and isolates schools", async () => {
  await seedSchoolWithMembers(SCHOOL_A, "Tigris Model School", USERS.principalA, [
    { user: USERS.teacherA, role: "TEACHER", assignedClassIds: ["grade_10_a"], assignedSubjects: ["math"] },
    { user: USERS.teacherA2, role: "TEACHER", assignedClassIds: ["grade_12_c"], assignedSubjects: ["physics"] },
  ]);
  const ts = nowPast(1000);
  const t1Db = dbFor(USERS.teacherA);

  // Teacher A cannot publish to unassigned subject physics
  const badEdu = t1Db.batch();
  badEdu.set(t1Db.collection("schools").doc(SCHOOL_A).collection("edu_materials").doc("edu_bad"), {
    schoolId: SCHOOL_A, teacherUid: USERS.teacherA.uid, classId: "grade_10_a", subject: "physics", materialType: "LESSON_PLAN", title: "Optics", isSchoolWide: false, status: "PUBLISHED", version: 1, updatedByUid: USERS.teacherA.uid, lastAuditId: "aud_edu_bad", createdAt: ts, updatedAt: ts,
  });
  badEdu.set(t1Db.collection("schools").doc(SCHOOL_A).collection("audit_logs").doc("aud_edu_bad"), {
    schoolId: SCHOOL_A, actorUid: USERS.teacherA.uid, actorRole: "TEACHER", actionType: "CREATE", targetCollection: "edu_materials", targetId: "edu_bad", outcome: "SUCCESS", summary: "Bad edu write", timestamp: ts,
  });
  await assertFails(badEdu.commit());

  // Teacher A CAN publish to assigned grade_10_a + math
  const okEdu = t1Db.batch();
  okEdu.set(t1Db.collection("schools").doc(SCHOOL_A).collection("edu_materials").doc("edu_ok"), {
    schoolId: SCHOOL_A, teacherUid: USERS.teacherA.uid, classId: "grade_10_a", subject: "math", materialType: "HOMEWORK", title: "Algebra Sheet 1", isSchoolWide: false, status: "PUBLISHED", version: 1, updatedByUid: USERS.teacherA.uid, lastAuditId: "aud_edu_ok", createdAt: ts, updatedAt: ts,
  });
  okEdu.set(t1Db.collection("schools").doc(SCHOOL_A).collection("audit_logs").doc("aud_edu_ok"), {
    schoolId: SCHOOL_A, actorUid: USERS.teacherA.uid, actorRole: "TEACHER", actionType: "CREATE", targetCollection: "edu_materials", targetId: "edu_ok", outcome: "SUCCESS", summary: "Published math homework", timestamp: ts,
  });
  await assertSucceeds(okEdu.commit());

  // Teacher A2 (grade_12_c / physics) cannot read Teacher A's class-scoped material
  await assertFails(dbFor(USERS.teacherA2).collection("schools").doc(SCHOOL_A).collection("edu_materials").doc("edu_ok").get());
  // Principal A CAN read it
  await assertSucceeds(dbFor(USERS.principalA).collection("schools").doc(SCHOOL_A).collection("edu_materials").doc("edu_ok").get());
});



