const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const DATABASE_ID = "ai-studio-android-weapp-893e4f90-480c-426c-810d-03237ffa554a";
const ALICE_UID = "alice_123";
const BOB_UID = "bob_456";
const CHARLIE_UID = "charlie_789";

before(async () => {
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      databaseId: DATABASE_ID,
      rules: fs.readFileSync("firestore.rules", "utf8"),
      host: "127.0.0.1",
      port: 8085,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  await testEnv.clearFirestore();
});

test("unauthenticated users cannot read or write users, friend_requests, or friends", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").get());
  await assertFails(
    unauthDb.collection("friend_requests").where("receiverId", "==", ALICE_UID).get()
  );
  await assertFails(
    unauthDb.collection("friends").where("userIds", "array-contains", ALICE_UID).get()
  );
  await assertFails(
    unauthDb.collection("friend_requests").doc("req_1").set({
      senderId: ALICE_UID,
      receiverId: BOB_UID,
      status: "pending",
      timestamp: new Date(Date.now() - 1000),
    })
  );
});

test("signed-in users can create their own directory profile and read other users", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      uid: ALICE_UID,
      displayName: "Amina Bello",
      username: "amina",
      photoUrl: "",
      city: "Kano",
      countryName: "Nigeria",
      countryFlag: "🇳🇬",
      friendIds: [],
      pendingRequestsCount: 0,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Cannot inject email or coins into another user or own profile
  await assertFails(
    bobDb.collection("users").doc(BOB_UID).set({
      uid: BOB_UID,
      displayName: "Bob",
      username: "bob",
      email: "bob@example.com",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Bob can query users directory
  await assertSucceeds(bobDb.collection("users").get());
  // Bob cannot overwrite Alice's displayName
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).update({ displayName: "Hacked" })
  );
});

test("friend_requests enforce sender/receiver ownership, valid status transitions, and increment", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("users").doc(BOB_UID).set({
      uid: BOB_UID,
      displayName: "Bob Musa",
      username: "bob",
      pendingRequestsCount: 0,
    });
  });

  // Alice sends friend request to Bob
  const reqRef = aliceDb.collection("friend_requests").doc(`${ALICE_UID}_${BOB_UID}`);
  await assertSucceeds(
    reqRef.set({
      senderId: ALICE_UID,
      receiverId: BOB_UID,
      status: "pending",
      timestamp: new Date(Date.now() - 1000),
    })
  );

  // Alice increments Bob's pendingRequestsCount by +1
  await assertSucceeds(
    aliceDb.collection("users").doc(BOB_UID).update({ pendingRequestsCount: 1 })
  );

  // Alice cannot increment by +10
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).update({ pendingRequestsCount: 11 })
  );

  // Alice cannot accept her own sent request
  await assertFails(
    reqRef.update({
      status: "accepted",
      timestamp: new Date(Date.now() - 1000),
    })
  );

  // Charlie cannot read or modify Alice->Bob request
  await assertFails(
    charlieDb.collection("friend_requests").doc(`${ALICE_UID}_${BOB_UID}`).get()
  );
  await assertFails(
    charlieDb.collection("friend_requests").doc(`${ALICE_UID}_${BOB_UID}`).update({
      status: "accepted",
      timestamp: new Date(Date.now() - 1000),
    })
  );

  // Bob queries his incoming requests (Rule matches receiverId == Bob)
  await assertSucceeds(
    bobDb.collection("friend_requests").where("receiverId", "==", BOB_UID).get()
  );

  // Bob confirms request and writes friendship to friends collection
  await assertSucceeds(
    bobDb.collection("friend_requests").doc(`${ALICE_UID}_${BOB_UID}`).update({
      status: "accepted",
      timestamp: new Date(Date.now() - 1000),
    })
  );
  await assertSucceeds(
    bobDb.collection("friends").doc(`${ALICE_UID}_${BOB_UID}`).set({
      userIds: [ALICE_UID, BOB_UID],
      user1Id: ALICE_UID,
      user2Id: BOB_UID,
      createdAt: new Date(Date.now() - 1000),
    })
  );

  // Charlie cannot read Bob & Alice's friendship or forge a friendship without himself
  await assertFails(
    charlieDb.collection("friends").doc(`${ALICE_UID}_${BOB_UID}`).get()
  );
  await assertFails(
    charlieDb.collection("friends").doc("forged").set({
      userIds: [ALICE_UID, BOB_UID],
      user1Id: ALICE_UID,
      user2Id: BOB_UID,
      createdAt: new Date(Date.now() - 1000),
    })
  );
});
