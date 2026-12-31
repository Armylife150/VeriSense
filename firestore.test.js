const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_user_001";
const BOB_UID = "bob_user_002";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validScanReportPayload(uid, overrides = {}) {
  return {
    userId: uid,
    question: "Did you tell the complete truth today?",
    truthLikelihoodPercent: 72,
    lieLikelihoodPercent: 28,
    stressDeceptionIndex: 28,
    verdictBand: "Mostly Truthful / Calm",
    executiveSummary: "Pupil dilation and vocal tone remained steady near baseline.",
    confidenceNote: "Calibrated baseline and vocal clip included; probabilistic estimate.",
    eyeMovementScore: 22,
    eyeMovementStatus: "Stable",
    eyeMovementDetail: "Steady central fixation with normal blink cadence.",
    pupilDilationScore: 25,
    pupilDilationStatus: "Stable",
    pupilDilationDetail: "Minor +2.1% pupil shift within normal cognitive load range.",
    microExpressionsScore: 20,
    microExpressionsStatus: "Calm",
    microExpressionsDetail: "Relaxed brow and neutral lip posture observed.",
    breathingVoiceScore: 30,
    breathingVoiceStatus: "Mild Shift",
    breathingVoiceDetail: "Even 14 BPM breathing with minimal pitch jitter.",
    keyCues: ["Steady central gaze", "Minimal pupil dilation"],
    factualEstimates: [
      {
        signalCategory: "Pupil Dilation",
        observedMeasurement: "+2.1% vs baseline",
        factualEstimate: "Low autonomic arousal consistent with calm recall.",
      },
    ],
    calibrationUsed: true,
    createdAt: new Date(Date.now() - 1000),
    ...overrides,
  };
}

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

test("Unauthenticated user cannot read or write scanReports", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("scanReports")
      .limit(50)
      .get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("scanReports")
      .doc("rep_001")
      .set(validScanReportPayload(ALICE_UID))
  );
});

test("Authenticated owner can create, bounded-list, get, and delete valid scanReport", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const ref = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("scanReports")
    .doc("rep_001");

  await assertSucceeds(ref.set(validScanReportPayload(ALICE_UID)));
  await assertSucceeds(ref.get());
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("scanReports")
      .orderBy("createdAt", "desc")
      .limit(50)
      .get()
  );
  await assertSucceeds(ref.delete());
});

test("Rejects unbounded list queries and oversized limits", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const col = aliceDb.collection("users").doc(ALICE_UID).collection("scanReports");

  await assertFails(col.orderBy("createdAt", "desc").get());
  await assertFails(col.orderBy("createdAt", "desc").limit(500).get());
});

test("Authenticated user cannot read, create, or delete another user's scanReports", async () => {
  await testEnv.withSecurityRulesDisabled(async (context) => {
    await context
      .firestore()
      .collection("users")
      .doc(BOB_UID)
      .collection("scanReports")
      .doc("bob_rep_1")
      .set(validScanReportPayload(BOB_UID));
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertFails(
    aliceDb
      .collection("users")
      .doc(BOB_UID)
      .collection("scanReports")
      .limit(50)
      .get()
  );
  await assertFails(
    aliceDb
      .collection("users")
      .doc(BOB_UID)
      .collection("scanReports")
      .doc("bob_rep_1")
      .get()
  );
  await assertFails(
    aliceDb
      .collection("users")
      .doc(BOB_UID)
      .collection("scanReports")
      .doc("bob_rep_1")
      .delete()
  );
  await assertFails(
    aliceDb
      .collection("users")
      .doc(BOB_UID)
      .collection("scanReports")
      .doc("alice_injected")
      .set(validScanReportPayload(ALICE_UID))
  );
});

test("Rejects shadow fields, @DocumentId id field, future timestamps, out-of-range/mismatched percentages, malformed nested arrays, and updates", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const col = aliceDb.collection("users").doc(ALICE_UID).collection("scanReports");

  // Shadow/ghost field
  await assertFails(
    col.doc("rep_ghost").set(validScanReportPayload(ALICE_UID, { isAdmin: true }))
  );

  // @DocumentId `id` key forbidden in payload
  await assertFails(
    col.doc("rep_with_id").set(validScanReportPayload(ALICE_UID, { id: "rep_with_id" }))
  );

  // Tampered future timestamp
  await assertFails(
    col
      .doc("rep_future")
      .set(validScanReportPayload(ALICE_UID, { createdAt: new Date(Date.now() + 60000) }))
  );

  // Score out of bounds
  await assertFails(
    col.doc("rep_oob").set(validScanReportPayload(ALICE_UID, { truthLikelihoodPercent: 150 }))
  );

  // Mismatched truth + lie != 100
  await assertFails(
    col.doc("rep_mismatch").set(
      validScanReportPayload(ALICE_UID, {
        truthLikelihoodPercent: 80,
        lieLikelihoodPercent: 80,
      })
    )
  );

  // Malformed or oversized element at index > 0 in keyCues (storage amplification / type bypass)
  await assertFails(
    col.doc("rep_bad_cue_len").set(
      validScanReportPayload(ALICE_UID, {
        keyCues: ["Valid cue", "A".repeat(200)],
      })
    )
  );
  await assertFails(
    col.doc("rep_bad_cue_type").set(
      validScanReportPayload(ALICE_UID, {
        keyCues: ["Valid cue", 12345],
      })
    )
  );

  // Malformed nested factualEstimates map with extra shadow field
  await assertFails(
    col.doc("rep_bad_est").set(
      validScanReportPayload(ALICE_UID, {
        factualEstimates: [
          {
            signalCategory: "Pupil Dilation",
            observedMeasurement: "+2.1%",
            factualEstimate: "Calm",
          },
          {
            signalCategory: "Injected",
            observedMeasurement: "0",
            factualEstimate: "Bad",
            evilExtra: "payload",
          },
        ],
      })
    )
  );

  // Immutable report cannot be updated after creation
  await assertSucceeds(col.doc("rep_immutable").set(validScanReportPayload(ALICE_UID)));
  await assertFails(
    col.doc("rep_immutable").update({ truthLikelihoodPercent: 99, lieLikelihoodPercent: 1 })
  );
});

function validInvestigationPayload(uid, overrides = {}) {
  const now = new Date(Date.now() - 1000);
  return {
    userId: uid,
    title: "Case #01 - Alibi Verification",
    subjectName: "Subject Alpha",
    notes: "Initial ocular and vocal scan recorded.",
    status: "OPEN",
    linkedReportId: "rep_001",
    question: "Were you at the office at 9 PM?",
    subjectResponse: "No, I was already home by eight thirty.",
    detailedLog: [
      {
        timestampLabel: "00:00",
        questionAsked: "Were you at the office at 9 PM?",
        responseGiven: "No, I was already home by eight thirty.",
        aiObservation: "Pupil expanded +11% during answer onset with brief gaze shift.",
        cueFlag: "Pupil Spike",
      },
    ],
    mediaFileName: "vid_a1b2c3d4e5f60708.mp4",
    snapshotFileName: "",
    mediaType: "VIDEO",
    truthLikelihoodPercent: 34,
    lieLikelihoodPercent: 66,
    stressDeceptionIndex: 64,
    verdictBand: "Elevated Stress Cues",
    executiveSummary: "Pupil dilation and pitch rise noted during key response.",
    keyCues: ["Pupil expansion +11%", "Vocal pitch shift"],
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

test("Authenticated owner can create, list (bounded), update notes/status, and delete saved investigations", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const col = aliceDb.collection("users").doc(ALICE_UID).collection("investigations");
  const ref = col.doc("case_001");

  await assertSucceeds(ref.set(validInvestigationPayload(ALICE_UID)));
  await assertSucceeds(ref.get());
  await assertSucceeds(col.orderBy("updatedAt", "desc").limit(50).get());
  await assertSucceeds(
    ref.update({
      title: "Case #01 - Follow-Up",
      subjectName: "Subject Alpha",
      notes: "Reviewed second video clip; discrepancy remains.",
      status: "REVIEWING",
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertSucceeds(ref.delete());
});

test("Investigations enforce auth, owner isolation, bounded list, immutable fields, and strict validation", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

  const aliceCol = aliceDb.collection("users").doc(ALICE_UID).collection("investigations");
  await assertSucceeds(aliceCol.doc("case_lock").set(validInvestigationPayload(ALICE_UID)));

  // Unauthenticated and cross-user denial
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("investigations").limit(50).get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("investigations").doc("case_lock").get()
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("investigations")
      .doc("case_lock")
      .update({ status: "CLOSED", updatedAt: new Date(Date.now() - 200) })
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("investigations").doc("case_lock").delete()
  );

  // Unbounded list query rejected
  await assertFails(aliceCol.orderBy("updatedAt", "desc").get());

  // Invalid status / empty title / mismatched truth+lie / shadow field rejected
  await assertFails(
    aliceCol.doc("bad_status").set(validInvestigationPayload(ALICE_UID, { status: "HACKED" }))
  );
  await assertFails(
    aliceCol.doc("empty_title").set(validInvestigationPayload(ALICE_UID, { title: "" }))
  );
  await assertFails(
    aliceCol.doc("bad_sum").set(
      validInvestigationPayload(ALICE_UID, {
        truthLikelihoodPercent: 70,
        lieLikelihoodPercent: 70,
      })
    )
  );
  await assertFails(
    aliceCol.doc("shadow").set(validInvestigationPayload(ALICE_UID, { adminFlag: true }))
  );

  // Cannot tamper immutable userId or createdAt on update
  await assertFails(
    aliceCol.doc("case_lock").update({
      userId: BOB_UID,
      updatedAt: new Date(Date.now() - 200),
    })
  );
  await assertFails(
    aliceCol.doc("case_lock").update({
      createdAt: new Date(Date.now() - 50000),
      updatedAt: new Date(Date.now() - 200),
    })
  );
});

test("Detailed AI log and evidence media fields enforce strict schema and reject path traversal", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const reportsCol = aliceDb.collection("users").doc(ALICE_UID).collection("scanReports");
  const casesCol = aliceDb.collection("users").doc(ALICE_UID).collection("investigations");

  // Valid scanReport with detailedLog + live capture audio & snapshot
  await assertSucceeds(
    reportsCol.doc("rep_with_log").set(
      validScanReportPayload(ALICE_UID, {
        subjectResponse: "Yes, I handed the badge directly to security.",
        detailedLog: [
          {
            timestampLabel: "00:00",
            questionAsked: "Did you return the badge?",
            responseGiven: "Yes, I handed the badge directly to security.",
            aiObservation: "Steady central fixation and neutral vocal pitch.",
            cueFlag: "Calm Baseline",
          },
        ],
        mediaFileName: "aud_1234abcd5678ef90.wav",
        snapshotFileName: "img_1234abcd5678ef90.jpg",
        mediaType: "LIVE_SCAN",
      })
    )
  );

  // Reject path traversal in mediaFileName and snapshotFileName
  await assertFails(
    casesCol.doc("bad_path_1").set(
      validInvestigationPayload(ALICE_UID, {
        mediaFileName: "../../etc/passwd.mp4",
      })
    )
  );
  await assertFails(
    casesCol.doc("bad_path_2").set(
      validInvestigationPayload(ALICE_UID, {
        snapshotFileName: "folder/img_1.jpg",
      })
    )
  );
  await assertFails(
    casesCol.doc("bad_ext").set(
      validInvestigationPayload(ALICE_UID, {
        mediaFileName: "payload.exe",
      })
    )
  );

  // Reject invalid mediaType
  await assertFails(
    casesCol.doc("bad_media_type").set(
      validInvestigationPayload(ALICE_UID, {
        mediaType: "REMOTE_URL",
      })
    )
  );

  // Reject shadow key inside detailedLog item
  await assertFails(
    casesCol.doc("bad_log_shadow").set(
      validInvestigationPayload(ALICE_UID, {
        detailedLog: [
          {
            timestampLabel: "00:00",
            questionAsked: "Test?",
            responseGiven: "Yes",
            aiObservation: "Calm",
            cueFlag: "Calm",
            evilKey: "inject",
          },
        ],
      })
    )
  );

  // Reject oversized detailedLog (> 4 items)
  const fiveEntries = Array.from({ length: 5 }, (_, i) => ({
    timestampLabel: `00:0${i}`,
    questionAsked: "Q",
    responseGiven: "A",
    aiObservation: "Obs",
    cueFlag: "Calm",
  }));
  await assertFails(
    casesCol.doc("bad_log_count").set(
      validInvestigationPayload(ALICE_UID, {
        detailedLog: fiveEntries,
      })
    )
  );

  // Full max-capacity payload (4 cues + 4 estimates + 4 detailedLog) must succeed cleanly
  const maxCues = Array.from({ length: 4 }, (_, i) => `Cue #${i + 1}`);
  const maxEstimates = Array.from({ length: 4 }, (_, i) => ({
    signalCategory: `Channel ${i + 1}`,
    observedMeasurement: `+${i + 1}.0%`,
    factualEstimate: `Grounded physiological note ${i + 1}.`,
  }));
  const maxLogs = Array.from({ length: 4 }, (_, i) => ({
    timestampLabel: `00:0${i}`,
    questionAsked: `Question segment ${i + 1}?`,
    responseGiven: `Spoken response segment ${i + 1}.`,
    aiObservation: `Observed biometric signal ${i + 1}.`,
    cueFlag: "Steady",
  }));
  await assertSucceeds(
    reportsCol.doc("rep_max_cap").set(
      validScanReportPayload(ALICE_UID, {
        keyCues: maxCues,
        factualEstimates: maxEstimates,
        detailedLog: maxLogs,
        subjectResponse: "Complete spoken response transcript.",
        mediaFileName: "vid_1234567890abcdef.mp4",
        snapshotFileName: "",
        mediaType: "VIDEO",
      })
    )
  );
  await assertSucceeds(
    casesCol.doc("case_max_cap").set(
      validInvestigationPayload(ALICE_UID, {
        keyCues: maxCues,
        detailedLog: maxLogs,
      })
    )
  );
});

function validAiMemoryPayload(uid, overrides = {}) {
  return {
    userId: uid,
    reportId: "rep_001",
    originalVerdict: "Elevated Stress Cues",
    userCorrection: "Looking up while thinking is normal for this person, not lying.",
    learnedLesson: "Do not treat brief upward recall gaze alone as deception unless paired with lip press AU24 or vocal pitch spike.",
    aiAcknowledgement: "Got it — I over-weighted upward recall gaze on its own. I've stored this rule and will require multi-channel convergence before flagging gaze shifts.",
    category: "Eye / Gaze",
    createdAt: new Date(Date.now() - 1000),
    ...overrides,
  };
}

test("AI memory rules enforce auth, owner isolation, bounded list, immutability, and strict validation", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

  const aliceCol = aliceDb.collection("users").doc(ALICE_UID).collection("aiMemory");
  const ref = aliceCol.doc("rule_001");

  // Owner create, get, bounded list, delete succeed
  await assertSucceeds(ref.set(validAiMemoryPayload(ALICE_UID)));
  await assertSucceeds(ref.get());
  await assertSucceeds(aliceCol.orderBy("createdAt", "desc").limit(25).get());

  // Unauthenticated and cross-user access denied
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("aiMemory").limit(25).get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("aiMemory").doc("rule_001").get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("aiMemory").doc("rule_001").delete()
  );

  // Unbounded or oversized list rejected
  await assertFails(aliceCol.orderBy("createdAt", "desc").get());
  await assertFails(aliceCol.orderBy("createdAt", "desc").limit(100).get());

  // Immutable update rejected
  await assertFails(ref.update({ learnedLesson: "Tampered rule" }));

  // Shadow field, empty correction, oversized lesson, future timestamp rejected
  await assertFails(
    aliceCol.doc("rule_shadow").set(validAiMemoryPayload(ALICE_UID, { admin: true }))
  );
  await assertFails(
    aliceCol.doc("rule_empty").set(validAiMemoryPayload(ALICE_UID, { userCorrection: "" }))
  );
  await assertFails(
    aliceCol.doc("rule_long").set(validAiMemoryPayload(ALICE_UID, { learnedLesson: "X".repeat(301) }))
  );
  await assertFails(
    aliceCol.doc("rule_future").set(
      validAiMemoryPayload(ALICE_UID, { createdAt: new Date(Date.now() + 60000) })
    )
  );

  // Owner delete succeeds
  await assertSucceeds(ref.delete());
});

function validFaceProfilePayload(uid, overrides = {}) {
  const now = new Date(Date.now() - 1000);
  const vec = Array.from({ length: 128 }, (_, i) => Number((Math.sin(i + 1) * 0.125).toFixed(5)));
  return {
    userId: uid,
    fullName: "Elena Vance",
    roleOrTitle: "Chief Operations Officer",
    organization: "Helios Logistics",
    primaryHandle: "@evance",
    notes: "Primary interview witness — enrolled from front-facing HD frame.",
    sourceLabel: "Photo Import",
    snapshotFileName: "img_face00112233aabb.jpg",
    faceEmbedding: vec,
    embeddingVersion: 1,
    sampleCount: 1,
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

test("Face profiles enforce auth, owner isolation, bounded list, 128-dim embedding validation, and immutable fields", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

  const aliceCol = aliceDb.collection("users").doc(ALICE_UID).collection("faceProfiles");
  const ref = aliceCol.doc("face_elena_01");

  // Owner create, get, bounded list, valid update succeed
  await assertSucceeds(ref.set(validFaceProfilePayload(ALICE_UID)));
  await assertSucceeds(ref.get());
  await assertSucceeds(aliceCol.orderBy("updatedAt", "desc").limit(50).get());
  await assertSucceeds(
    ref.update({
      roleOrTitle: "VP Operations",
      sampleCount: 2,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Unauthenticated and cross-user isolation
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("faceProfiles").limit(50).get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("faceProfiles").doc("face_elena_01").get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("faceProfiles").doc("face_elena_01").delete()
  );

  // Unbounded or oversized list rejected
  await assertFails(aliceCol.orderBy("updatedAt", "desc").get());
  await assertFails(aliceCol.orderBy("updatedAt", "desc").limit(100).get());

  // Wrong embedding length, out-of-range embedding value, path traversal snapshot, shadow field rejected
  await assertFails(
    aliceCol.doc("bad_len").set(validFaceProfilePayload(ALICE_UID, { faceEmbedding: [0.1, 0.2] }))
  );
  const badRangeVec = Array.from({ length: 128 }, () => 5.0);
  await assertFails(
    aliceCol.doc("bad_range").set(validFaceProfilePayload(ALICE_UID, { faceEmbedding: badRangeVec }))
  );
  await assertFails(
    aliceCol.doc("bad_path").set(validFaceProfilePayload(ALICE_UID, { snapshotFileName: "../secret.jpg" }))
  );
  await assertFails(
    aliceCol.doc("bad_shadow").set(validFaceProfilePayload(ALICE_UID, { adminOverride: true }))
  );

  // Cannot tamper immutable userId or createdAt on update
  await assertFails(
    ref.update({
      userId: BOB_UID,
      updatedAt: new Date(Date.now() - 200),
    })
  );
  await assertFails(
    ref.update({
      createdAt: new Date(Date.now() - 50000),
      updatedAt: new Date(Date.now() - 200),
    })
  );

  // Owner delete succeeds
  await assertSucceeds(ref.delete());
});

function validSubjectBaselinePayload(uid, overrides = {}) {
  const now = new Date(Date.now() - 1000);
  const vp = Array.from({ length: 16 }, (_, i) => Number((Math.cos(i + 1) * 0.25).toFixed(5)));
  return {
    userId: uid,
    subjectKey: "elena vance",
    subjectName: "Elena Vance",
    restingPupilRatio: 0.34,
    restingBlinkRatePerMin: 14.5,
    restingBrowTension: 0.22,
    restingLipCompression: 0.24,
    restingVoicePitchHz: 188.0,
    restingBreathRateBpm: 13.5,
    voiceprintVector: vp,
    sampleSeconds: 10,
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

test("Subject baselines enforce auth, owner isolation, bounded list, voiceprint validation, and immutable fields", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

  const aliceCol = aliceDb.collection("users").doc(ALICE_UID).collection("subjectBaselines");
  const ref = aliceCol.doc("bl_elena_vance");

  // Owner create (with 16-dim voiceprint & empty voiceprint), get, bounded list, valid update succeed
  await assertSucceeds(ref.set(validSubjectBaselinePayload(ALICE_UID)));
  await assertSucceeds(
    aliceCol.doc("bl_silent_subject").set(
      validSubjectBaselinePayload(ALICE_UID, {
        subjectKey: "silent subject",
        subjectName: "Silent Subject",
        voiceprintVector: [],
      })
    )
  );
  await assertSucceeds(ref.get());
  await assertSucceeds(aliceCol.orderBy("updatedAt", "desc").limit(50).get());
  await assertSucceeds(
    ref.update({
      subjectName: "Elena Vance (Updated)",
      restingPupilRatio: 0.36,
      restingBlinkRatePerMin: 15.0,
      restingBrowTension: 0.2,
      restingLipCompression: 0.21,
      restingVoicePitchHz: 190.0,
      restingBreathRateBpm: 14.0,
      voiceprintVector: Array.from({ length: 16 }, () => 0.125),
      sampleSeconds: 10,
      updatedAt: new Date(Date.now() - 400),
    })
  );

  // Unauthenticated and cross-user isolation
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("subjectBaselines").limit(50).get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("subjectBaselines").doc("bl_elena_vance").get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("subjectBaselines").doc("bl_elena_vance").delete()
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("subjectBaselines")
      .doc("bl_elena_vance")
      .update({ subjectName: "Hijacked", updatedAt: new Date(Date.now() - 200) })
  );

  // Unbounded or oversized list rejected
  await assertFails(aliceCol.orderBy("updatedAt", "desc").get());
  await assertFails(aliceCol.orderBy("updatedAt", "desc").limit(100).get());

  // Malformed voiceprint length, out-of-range vector values, out-of-bounds pitch, shadow field, future timestamp rejected
  await assertFails(
    aliceCol.doc("bl_bad_vp_len").set(validSubjectBaselinePayload(ALICE_UID, { voiceprintVector: [0.1, 0.2, 0.3] }))
  );
  await assertFails(
    aliceCol.doc("bl_bad_vp_range").set(
      validSubjectBaselinePayload(ALICE_UID, { voiceprintVector: Array.from({ length: 16 }, () => 3.5) })
    )
  );
  await assertFails(
    aliceCol.doc("bl_bad_pitch").set(validSubjectBaselinePayload(ALICE_UID, { restingVoicePitchHz: 999.0 }))
  );
  await assertFails(
    aliceCol.doc("bl_shadow").set(validSubjectBaselinePayload(ALICE_UID, { adminRole: true }))
  );
  await assertFails(
    aliceCol.doc("bl_future").set(
      validSubjectBaselinePayload(ALICE_UID, { updatedAt: new Date(Date.now() + 60000) })
    )
  );

  // Cannot tamper immutable userId, subjectKey, or createdAt on update
  await assertFails(
    ref.update({
      userId: BOB_UID,
      updatedAt: new Date(Date.now() - 200),
    })
  );
  await assertFails(
    ref.update({
      subjectKey: "tampered",
      updatedAt: new Date(Date.now() - 200),
    })
  );
  await assertFails(
    ref.update({
      createdAt: new Date(Date.now() - 50000),
      updatedAt: new Date(Date.now() - 200),
    })
  );

  // Owner delete succeeds
  await assertSucceeds(ref.delete());
});

