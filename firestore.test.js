const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const VIEWER_UID = "viewer_alice_123";
const SHARER_UID = "sharer_bob_456";
const INTRUDER_UID = "intruder_eve_789";
const CODE = "482913";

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

function nowPast(msOffset = 2000) {
  return new Date(Date.now() - msOffset);
}

test("Unauthenticated user cannot read or write mirror_sessions", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("mirror_sessions").doc(CODE).get());
  await assertFails(
    unauthDb.collection("mirror_sessions").doc(CODE).set({
      viewerUid: VIEWER_UID,
      status: "waiting",
      offerSeq: 0,
      answerSeq: 0,
      createdAt: nowPast(),
      updatedAt: nowPast(),
    })
  );
  await assertFails(unauthDb.collection("mirror_sessions").get());
});

test("Full valid signaling flow: viewer creates, sharer joins, SDP & ICE exchange, stop", async () => {
  const viewerDb = testEnv.authenticatedContext(VIEWER_UID).firestore();
  const sharerDb = testEnv.authenticatedContext(SHARER_UID).firestore();
  const intruderDb = testEnv.authenticatedContext(INTRUDER_UID).firestore();

  // Sharer checks non-existent code -> succeeds with exists == false
  const missingSnap = await assertSucceeds(
    sharerDb.collection("mirror_sessions").doc("111222").get()
  );
  if (missingSnap.exists) {
    throw new Error("Expected missing code to not exist");
  }

  // Invalid code format rejected
  await assertFails(
    viewerDb.collection("mirror_sessions").doc("12345").set({
      viewerUid: VIEWER_UID,
      status: "waiting",
      offerSeq: 0,
      answerSeq: 0,
      createdAt: nowPast(),
      updatedAt: nowPast(),
    })
  );

  // Viewer creates waiting session
  const created = nowPast(10000);
  await assertSucceeds(
    viewerDb.collection("mirror_sessions").doc(CODE).set({
      viewerUid: VIEWER_UID,
      status: "waiting",
      offerSeq: 0,
      answerSeq: 0,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Blanket list rejected
  await assertFails(intruderDb.collection("mirror_sessions").get());

  // Sharer reads waiting session & joins it
  await assertSucceeds(sharerDb.collection("mirror_sessions").doc(CODE).get());
  await assertSucceeds(
    sharerDb.collection("mirror_sessions").doc(CODE).update({
      sharerUid: SHARER_UID,
      status: "connecting",
      updatedAt: nowPast(8000),
    })
  );

  // Intruder cannot read, hijack, or update an active session
  await assertFails(intruderDb.collection("mirror_sessions").doc(CODE).get());
  await assertFails(
    intruderDb.collection("mirror_sessions").doc(CODE).update({
      sharerUid: INTRUDER_UID,
      status: "connecting",
      updatedAt: nowPast(7000),
    })
  );

  // Sharer posts SDP offer
  await assertSucceeds(
    sharerDb.collection("mirror_sessions").doc(CODE).update({
      offerSdp: "v=0\r\no=- 123 2 IN IP4 127.0.0.1\r\n",
      offerType: "offer",
      offerSeq: 1,
      status: "connecting",
      updatedAt: nowPast(6000),
    })
  );

  // Viewer posts SDP answer & marks connected
  await assertSucceeds(
    viewerDb.collection("mirror_sessions").doc(CODE).update({
      answerSdp: "v=0\r\no=- 456 2 IN IP4 127.0.0.1\r\n",
      answerType: "answer",
      answerSeq: 1,
      status: "connected",
      updatedAt: nowPast(5000),
    })
  );

  // ICE candidate exchange (matches Kotlin queries with whereEqualTo)
  await assertSucceeds(
    sharerDb
      .collection("mirror_sessions")
      .doc(CODE)
      .collection("sharerCandidates")
      .doc("cand_1")
      .set({
        viewerUid: VIEWER_UID,
        sharerUid: SHARER_UID,
        senderUid: SHARER_UID,
        sdpMid: "0",
        sdpMLineIndex: 0,
        candidate: "candidate:1 1 UDP 2122252543 192.0.2.1 54321 typ host",
        round: 1,
        createdAt: nowPast(4000),
      })
  );

  await assertSucceeds(
    viewerDb
      .collection("mirror_sessions")
      .doc(CODE)
      .collection("sharerCandidates")
      .where("viewerUid", "==", VIEWER_UID)
      .get()
  );

  // Intruder cannot read or spoof ICE candidates
  await assertFails(
    intruderDb
      .collection("mirror_sessions")
      .doc(CODE)
      .collection("sharerCandidates")
      .where("viewerUid", "==", VIEWER_UID)
      .get()
  );
  await assertFails(
    intruderDb
      .collection("mirror_sessions")
      .doc(CODE)
      .collection("viewerCandidates")
      .doc("cand_evil")
      .set({
        viewerUid: VIEWER_UID,
        sharerUid: SHARER_UID,
        senderUid: INTRUDER_UID,
        sdpMid: "0",
        sdpMLineIndex: 0,
        candidate: "candidate:evil",
        round: 1,
        createdAt: nowPast(3000),
      })
  );

  await assertSucceeds(
    viewerDb
      .collection("mirror_sessions")
      .doc(CODE)
      .collection("viewerCandidates")
      .doc("cand_v1")
      .set({
        viewerUid: VIEWER_UID,
        sharerUid: SHARER_UID,
        senderUid: VIEWER_UID,
        sdpMid: "0",
        sdpMLineIndex: 0,
        candidate: "candidate:2 1 UDP 2122252543 198.51.100.2 12345 typ host",
        round: 1,
        createdAt: nowPast(3000),
      })
  );

  await assertSucceeds(
    sharerDb
      .collection("mirror_sessions")
      .doc(CODE)
      .collection("viewerCandidates")
      .where("sharerUid", "==", SHARER_UID)
      .get()
  );

  // Reject ghost field and future timestamp
  await assertFails(
    viewerDb.collection("mirror_sessions").doc(CODE).update({
      isAdmin: true,
      updatedAt: nowPast(2000),
    })
  );
  await assertFails(
    viewerDb.collection("mirror_sessions").doc(CODE).update({
      status: "connected",
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  // Sharer stops session -> terminal lock blocks subsequent updates
  await assertSucceeds(
    sharerDb.collection("mirror_sessions").doc(CODE).update({
      status: "ended",
      endedBy: "sharer",
      endedReason: "Stopped by sharer",
      updatedAt: nowPast(1000),
    })
  );
  await assertFails(
    viewerDb.collection("mirror_sessions").doc(CODE).update({
      status: "connected",
      updatedAt: nowPast(500),
    })
  );
});

test("Viewer can stop a waiting session before any sharer joins", async () => {
  const viewerDb = testEnv.authenticatedContext(VIEWER_UID).firestore();
  const created = nowPast(5000);
  await assertSucceeds(
    viewerDb.collection("mirror_sessions").doc("901234").set({
      viewerUid: VIEWER_UID,
      status: "waiting",
      offerSeq: 0,
      answerSeq: 0,
      createdAt: created,
      updatedAt: created,
    })
  );
  await assertSucceeds(
    viewerDb.collection("mirror_sessions").doc("901234").update({
      status: "ended",
      endedBy: "viewer",
      endedReason: "Stopped by viewer",
      updatedAt: nowPast(1000),
    })
  );
});
