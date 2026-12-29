const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_123";
const BOB_UID = "bob_456";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

function sampleRecord(userId, overrides = {}) {
  const now = new Date(Date.now() - 5000);
  return {
    userId,
    category: "ENERGY",
    sourceType: "USER_OBSERVATION",
    sourceName: "Manual Entry",
    title: "Afternoon energy check-in",
    numericValue: 6,
    unit: "/10",
    recordedAtEpochMs: Date.now() - 10000,
    timezoneOffset: "UTC-08:00",
    notes: "Slept modestly well last night.",
    qualityNote: "Subjective self-report",
    unvalidated: false,
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

test("Unauthenticated users cannot read or write any user subcollection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("health_records").get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("health_records")
      .doc("rec_1")
      .set(sampleRecord(ALICE_UID))
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("due_diligence").get()
  );
});

test("Owner can create, list, update, and delete health_records with valid Kotlin payloads", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const col = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("health_records");

  // Empty list must succeed
  await assertSucceeds(col.get());

  // Valid create (no @DocumentId `id` field)
  await assertSucceeds(col.doc("rec_1").set(sampleRecord(ALICE_UID)));

  // Valid partial update preserving createdAt and userId
  await assertSucceeds(
    col.doc("rec_1").update({
      numericValue: 7,
      notes: "Updated after a walk.",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject ghost field / @DocumentId id field on create
  await assertFails(
    col.doc("rec_2").set(sampleRecord(ALICE_UID, { id: "rec_2" }))
  );

  // Reject future timestamp
  await assertFails(
    col
      .doc("rec_3")
      .set(sampleRecord(ALICE_UID, { createdAt: new Date(Date.now() + 60000) }))
  );

  // Reject immutable createdAt mutation
  await assertFails(
    col.doc("rec_1").update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject bad enum
  await assertFails(
    col.doc("rec_4").set(sampleRecord(ALICE_UID, { sourceType: "MAGIC_GUESS" }))
  );

  // Valid delete
  await assertSucceeds(col.doc("rec_1").delete());
});

test("Cross-user isolation blocks reading and mutating another user's data", async () => {
  await testEnv.withSecurityRulesDisabled(async (context) => {
    await context
      .firestore()
      .collection("users")
      .doc(BOB_UID)
      .collection("health_records")
      .doc("bob_rec")
      .set(sampleRecord(BOB_UID));
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobCol = aliceDb
    .collection("users")
    .doc(BOB_UID)
    .collection("health_records");

  await assertFails(bobCol.get());
  await assertFails(bobCol.doc("bob_rec").get());
  await assertFails(bobCol.doc("bob_rec").update({ notes: "hijack" }));
  await assertFails(bobCol.doc("bob_rec").delete());
});

test("Owner can manage due_diligence, import_batches, visit_preps, and coach_messages", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const userRef = aliceDb.collection("users").doc(ALICE_UID);
  const ts = new Date(Date.now() - 5000);

  await assertSucceeds(
    userRef.collection("due_diligence").doc("item_1").set({
      userId: ALICE_UID,
      itemNumber: 1,
      category: "Identity & Hardware",
      status: "NOT_ASKED",
      answerNote: "",
      evidenceRef: "",
      createdAt: ts,
      updatedAt: ts,
    })
  );

  await assertSucceeds(
    userRef.collection("due_diligence").doc("item_1").update({
      status: "ASKED",
      answerNote: "Emailed supplier requesting unit label photos.",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Cannot mutate itemNumber
  await assertFails(
    userRef.collection("due_diligence").doc("item_1").update({
      itemNumber: 2,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  await assertSucceeds(
    userRef.collection("import_batches").doc("batch_1").set({
      userId: ALICE_UID,
      sourceName: "Dexcom G7 CSV",
      fileName: "Clarity_Export.csv",
      recordCount: 120,
      unit: "mmol/L",
      timezoneNote: "UTC-08:00",
      dateRangeLabel: "Dec 1 - Dec 14",
      createdAt: ts,
      updatedAt: ts,
    })
  );

  await assertSucceeds(
    userRef.collection("visit_preps").doc("prep_1").set({
      userId: ALICE_UID,
      title: "GP Follow-Up Prep",
      timeWindow: "Last 30 days",
      summary: "No diagnosis asserted; summarizing logged observations.",
      limitations: "Small sample size; E910 unverified and excluded.",
      questions: ["Are follow-up blood markers useful?"],
      evidenceCount: 12,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  await assertSucceeds(
    userRef.collection("coach_messages").doc("msg_1").set({
      userId: ALICE_UID,
      role: "USER",
      text: "What should I ask my doctor about energy dips?",
      evidenceNote: "0 records attached",
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Coach messages are append-only (no update)
  await assertFails(
    userRef.collection("coach_messages").doc("msg_1").update({
      text: "Tampered",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Owner can store chunked raw_captures, sync_status, gatt_snapshots, diagnostic_events, and diagnostic_reports with strict bounds", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const aliceRef = aliceDb.collection("users").doc(ALICE_UID);
  const ts = new Date(Date.now() - 5000);
  const hash = "a".repeat(64);

  // Valid raw capture + chunk
  await assertSucceeds(
    aliceRef.collection("raw_captures").doc("cap_1").set({
      userId: ALICE_UID,
      sourcePipeline: "BLE_OPEN_GATT",
      captureKind: "ECG_CAPTURE",
      deviceFingerprint: "E910-EEFF",
      byteLength: 10,
      chunkCount: 1,
      sha256: hash,
      parserVersion: "raw_v1",
      startedAtEpochMs: Date.now() - 10000,
      endedAtEpochMs: Date.now() - 9000,
      timezoneOffset: "UTC-08:00",
      unvalidated: true,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertSucceeds(
    aliceRef.collection("raw_captures").doc("cap_1").collection("chunks").doc("chunk_0").set({
      userId: ALICE_UID,
      chunkIndex: 0,
      rawByteLength: 10,
      base64Data: "AAECAwQFBgcICQ==",
      sha256: hash,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Reject oversized chunk (> 128 KB raw)
  await assertFails(
    aliceRef.collection("raw_captures").doc("cap_1").collection("chunks").doc("chunk_1").set({
      userId: ALICE_UID,
      chunkIndex: 1,
      rawByteLength: 200000,
      base64Data: "AA==",
      sha256: hash,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Cross-user cannot read raw captures or diagnostic reports
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("raw_captures").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("diagnostic_events").get());

  // Valid sync status, GATT snapshot, diagnostic event, diagnostic report
  await assertSucceeds(
    aliceRef.collection("sync_status").doc("all_pipelines").set({
      userId: ALICE_UID,
      sourceKey: "all_pipelines",
      state: "IDLE",
      lastSyncedAtEpochMs: Date.now() - 1000,
      lastSummary: "HC +0, CSV +0",
      pendingQueueCount: 0,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertSucceeds(
    aliceRef.collection("gatt_snapshots").doc("gatt_1").set({
      userId: ALICE_UID,
      deviceFingerprint: "E910-EEFF",
      mtuNegotiated: 247,
      serviceCount: 3,
      characteristicCount: 7,
      summaryJson: "[]",
      probedAtEpochMs: Date.now() - 2000,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertSucceeds(
    aliceRef.collection("diagnostic_events").doc("evt_1").set({
      userId: ALICE_UID,
      severity: "INFO",
      subsystem: "BLE",
      eventCode: "GATT_PROBE_DONE",
      message: "Discovered 3 services.",
      durationMs: 420,
      errorCode: "",
      mappingField: "",
      deviceFingerprint: "E910-EEFF",
      appVersion: "1.0",
      osApi: 35,
      occurredAtEpochMs: Date.now() - 2000,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertSucceeds(
    aliceRef.collection("diagnostic_reports").doc("rep_1").set({
      userId: ALICE_UID,
      title: "E910 Diag",
      redactionLevel: "METADATA_ONLY",
      bundleJson: "{}",
      aiReviewText: "Review text",
      eventCount: 1,
      generatedAtEpochMs: Date.now() - 1000,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Reject invalid redactionLevel enum
  await assertFails(
    aliceRef.collection("diagnostic_reports").doc("rep_bad").set({
      userId: ALICE_UID,
      title: "Bad",
      redactionLevel: "LEAK_ALL",
      bundleJson: "{}",
      aiReviewText: "",
      eventCount: 0,
      generatedAtEpochMs: Date.now() - 1000,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Accept chunked overflow pointer fields on diagnostic_reports
  await assertSucceeds(
    aliceRef.collection("diagnostic_reports").doc("rep_chunked").set({
      userId: ALICE_UID,
      title: "Full Probe: E910-46B4",
      redactionLevel: "MASKED_SAMPLES",
      bundleJson: JSON.stringify({ payloadChunked: true, truncated: false }),
      aiReviewText: "",
      eventCount: 6,
      generatedAtEpochMs: Date.now() - 500,
      fullPayloadCaptureId: "cap_probe_1",
      fullPayloadSha256: hash,
      fullPayloadByteLength: 64200,
      payloadChunked: true,
      createdAt: ts,
      updatedAt: ts,
    })
  );
});

test("Bridge status and commands enforce owner-only access, bounded read-only probe schema, and immutability", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const aliceRef = aliceDb.collection("users").doc(ALICE_UID);
  const now = Date.now() - 5000;
  const ts = new Date(now);

  const validStatus = {
    userId: ALICE_UID,
    deviceId: "pixel6_primary",
    bridgeEnabled: true,
    diagnosticsScreenOpen: true,
    blePermissionGranted: true,
    bluetoothEnabled: true,
    bandBondState: "BONDED",
    bandConnectionState: "CONNECTED",
    activeCommandId: "",
    lastReportId: "rep_chunked",
    lastHeartbeatEpochMs: now,
    appVersion: "4.0",
    osApi: 36,
    createdAt: ts,
    updatedAt: ts,
  };

  // Valid owner bridge_status create/update
  await assertSucceeds(aliceRef.collection("bridge_status").doc("pixel6_primary").set(validStatus));
  await assertSucceeds(
    aliceRef.collection("bridge_status").doc("pixel6_primary").update({
      diagnosticsScreenOpen: false,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  // Cannot delete status or inject raw MAC/hex field
  await assertFails(aliceRef.collection("bridge_status").doc("pixel6_primary").delete());
  await assertFails(
    aliceRef.collection("bridge_status").doc("pixel6_bad").set({
      ...validStatus,
      rawMac: "21:BE:96:99:46:B4",
    })
  );

  // Cross-user and unauth cannot read status or commands
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("bridge_status").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("bridge_status").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("bridge_commands").get());

  const validCmd = {
    userId: ALICE_UID,
    commandType: "RUN_FULL_PROBE",
    probeName: "full_read_only_probe",
    listenWindowSec: 10,
    redactionLevel: "MASKED_SAMPLES",
    status: "PENDING",
    requestedAtEpochMs: now,
    expiresAtEpochMs: now + 180000,
    startedAtEpochMs: 0,
    completedAtEpochMs: 0,
    resultReportId: "",
    resultCaptureId: "",
    errorCode: "",
    errorMessage: "",
    createdAt: ts,
    updatedAt: ts,
  };

  await assertSucceeds(aliceRef.collection("bridge_commands").doc("cmd_1").set(validCmd));

  // Owner can update lifecycle status & result pointers
  await assertSucceeds(
    aliceRef.collection("bridge_commands").doc("cmd_1").update({
      status: "COMPLETED",
      startedAtEpochMs: now + 1000,
      completedAtEpochMs: now + 12000,
      resultReportId: "rep_chunked",
      resultCaptureId: "cap_probe_1",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject immutable parameter tampering and deletion
  await assertFails(
    aliceRef.collection("bridge_commands").doc("cmd_1").update({
      probeName: "wipe_device",
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(aliceRef.collection("bridge_commands").doc("cmd_1").delete());

  // Reject arbitrary BLE write / UUID / hex fields, bad listen window, bad redaction
  await assertFails(
    aliceRef.collection("bridge_commands").doc("cmd_write").set({
      ...validCmd,
      commandType: "BLE_WRITE",
    })
  );
  await assertFails(
    aliceRef.collection("bridge_commands").doc("cmd_uuid").set({
      ...validCmd,
      charUuid: "0000fee1-0000-1000-8000-00805f9b34fb",
    })
  );
  await assertFails(
    aliceRef.collection("bridge_commands").doc("cmd_long").set({
      ...validCmd,
      listenWindowSec: 60,
    })
  );
  await assertFails(
    aliceRef.collection("bridge_commands").doc("cmd_raw").set({
      ...validCmd,
      redactionLevel: "OPT_IN_READINGS",
    })
  );
});

