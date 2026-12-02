const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_uid_101";
const BOB_UID = "bob_uid_202";
const CAROL_UID = "carol_uid_303";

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

test("Unauthenticated requests are denied on all collections", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").where("discoverable", "==", true).get());
  await assertFails(unauthDb.collection("conversations").where("memberUids", "array-contains", ALICE_UID).get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      age: 26,
      publicKeyB64: "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAE",
      verified: false,
      discoverable: true,
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("User profile creation, shadow-update rejection, and atomic verification batch", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);

  // Reject creating profile with verified: true directly
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      age: 26,
      publicKeyB64: "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAE",
      verified: true,
      discoverable: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Reject creating profile with @DocumentId `id` field
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).set({
      id: ALICE_UID,
      userId: ALICE_UID,
      displayName: "Alice",
      age: 26,
      publicKeyB64: "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAE",
      verified: false,
      discoverable: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Valid unverified profile create succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      age: 26,
      bio: "Mountain hiker and photographer",
      cityLabel: "Seattle, WA",
      approxLat: 47.61,
      approxLng: -122.33,
      publicKeyB64: "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAE",
      interests: ["Hiking", "Film"],
      verified: false,
      discoverable: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Shadow update trying to flip verified=true without VerificationSubmission fails
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      verified: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Atomic batch: create VerificationSubmission + update verified=true succeeds
  const batch = aliceDb.batch();
  const verifId = "verif_001";
  const verifRef = aliceDb.collection("users").doc(ALICE_UID).collection("verifications").doc(verifId);
  const userRef = aliceDb.collection("users").doc(ALICE_UID);
  const now = new Date(Date.now() - 500);
  batch.set(verifRef, {
    userId: ALICE_UID,
    livenessPassed: true,
    landmarkSimilarity: 0.93,
    selfieDigestSha256: "a".repeat(64),
    profilePhotoDigestSha256: "b".repeat(64),
    challengeSteps: ["CENTER", "SMILE", "TURN_LEFT"],
    status: "VERIFIED",
    createdAt: now,
  });
  batch.update(userRef, {
    verified: true,
    verificationScore: 0.93,
    lastVerificationId: verifId,
    updatedAt: now,
  });
  await assertSucceeds(batch.commit());

  // Cross-user profile tamper fails
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).update({
      bio: "Hacked",
      updatedAt: new Date(Date.now() - 100),
    })
  );
});

test("Discovery query alignment and private subcollection isolation", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    const ts = new Date(Date.now() - 10000);
    await db.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      age: 26,
      publicKeyB64: "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAE",
      verified: true,
      discoverable: true,
      createdAt: ts,
      updatedAt: ts,
    });
    await db.collection("users").doc(BOB_UID).set({
      userId: BOB_UID,
      displayName: "Bob Hidden",
      age: 29,
      publicKeyB64: "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAE",
      verified: false,
      discoverable: false,
      createdAt: ts,
      updatedAt: ts,
    });
    await db.collection("users").doc(BOB_UID).collection("private").doc("settings").set({
      userId: BOB_UID,
      liveSafetyShareEnabled: true,
      shareExactCityOnly: true,
      maxDistanceKm: 50,
      batteryTier: "BALANCED",
      offlineTravelEnabled: false,
      createdAt: ts,
      updatedAt: ts,
    });
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  // Filtered discovery query succeeds
  await assertSucceeds(
    aliceDb.collection("users").where("discoverable", "==", true).get()
  );
  // Unfiltered discovery list fails
  await assertFails(aliceDb.collection("users").get());
  // Hidden profile get by another user fails
  await assertFails(aliceDb.collection("users").doc(BOB_UID).get());
  // Private settings of another user fail
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).collection("private").doc("settings").get()
  );
  // Owner private settings succeed
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertSucceeds(
    bobDb.collection("users").doc(BOB_UID).collection("private").doc("settings").get()
  );
});

test("E2EE conversations, messages, and free calls enforce membership and immutability", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const carolDb = testEnv.authenticatedContext(CAROL_UID).firestore();
  const ts = new Date(Date.now() - 5000);
  const convId = "conv_alice_bob";

  await assertSucceeds(
    aliceDb.collection("conversations").doc(convId).set({
      title: "Alice & Bob",
      type: "DIRECT",
      creatorId: ALICE_UID,
      memberUids: [ALICE_UID, BOB_UID],
      memberNames: { [ALICE_UID]: "Alice", [BOB_UID]: "Bob" },
      wrappedKeys: { [ALICE_UID]: "wrapA", [BOB_UID]: "wrapB" },
      createdAt: ts,
      updatedAt: ts,
    })
  );

  await assertSucceeds(
    aliceDb.collection("conversations").doc("conv_alice_carol").set({
      title: "Alice & Carol",
      type: "DIRECT",
      creatorId: ALICE_UID,
      memberUids: [ALICE_UID, CAROL_UID],
      memberNames: { [ALICE_UID]: "Alice", [CAROL_UID]: "Carol" },
      wrappedKeys: { [ALICE_UID]: "wrapA", [CAROL_UID]: "wrapC" },
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Member query succeeds; unfiltered query and non-member access fail
  await assertSucceeds(
    bobDb.collection("conversations").where("memberUids", "array-contains", BOB_UID).get()
  );
  await assertFails(bobDb.collection("conversations").get());
  await assertFails(carolDb.collection("conversations").doc(convId).get());

  // Send E2EE photo/text message as Bob
  const msgRef = bobDb.collection("conversations").doc(convId).collection("messages").doc("msg_1");
  await assertSucceeds(
    msgRef.set({
      conversationId: convId,
      senderId: BOB_UID,
      senderName: "Bob",
      memberUids: [ALICE_UID, BOB_UID],
      msgType: "TEXT",
      ciphertextB64: "dGVzdF9jaXBoZXJ0ZXh0",
      ivB64: "MTIzNDU2Nzg5MDEy",
      createdAt: new Date(Date.now() - 1000),
    })
  );

  // Carol cannot inject a message, list unfiltered messages, or read Bob's message
  await assertFails(
    carolDb.collection("conversations").doc(convId).collection("messages").get()
  );
  await assertFails(
    carolDb.collection("conversations").doc(convId).collection("messages").doc("msg_1").get()
  );
  await assertFails(
    carolDb.collection("conversations").doc(convId).collection("messages").doc("msg_2").set({
      conversationId: convId,
      senderId: CAROL_UID,
      senderName: "Carol",
      memberUids: [ALICE_UID, BOB_UID, CAROL_UID],
      msgType: "TEXT",
      ciphertextB64: "aW5qZWN0ZWQ=",
      ivB64: "MTIzNDU2Nzg5MDEy",
      createdAt: new Date(Date.now() - 1000),
    })
  );

  // Call session creation & terminal state lock
  const callRef = aliceDb.collection("conversations").doc(convId).collection("calls").doc("call_1");
  await assertSucceeds(
    callRef.set({
      conversationId: convId,
      callerId: ALICE_UID,
      callerName: "Alice",
      memberUids: [ALICE_UID, BOB_UID],
      callType: "AUDIO",
      status: "RINGING",
      safetyCode: "8492-1047",
      durationSec: 0,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertSucceeds(
    callRef.update({
      status: "ENDED",
      durationSec: 142,
      updatedAt: new Date(Date.now() - 500),
    })
  );
  // Once ENDED, further updates must fail (Terminal State Lock)
  await assertFails(
    callRef.update({
      status: "ACTIVE",
      durationSec: 200,
      updatedAt: new Date(Date.now() - 100),
    })
  );
});
