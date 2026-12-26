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
const CHARLIE_UID = "charlie_789";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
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

test("Unauthenticated user cannot read or write synced notes or sharedNotes", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("notes").get());
  await assertFails(unauthDb.collection("sharedNotes").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("notes").doc("note_1").set({
      userId: ALICE_UID,
      title: "Unauth",
      content: "Test",
      noteType: "TEXT",
      pinned: false,
      favorite: false,
      locked: false,
      trashed: false,
      archived: false,
      version: 1,
      localModifiedEpochMs: 1000,
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Authenticated owner can create, list, and partially update synced notes and folders", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const past = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      email: "alice@example.com",
      deviceName: "Pixel",
      createdAt: past,
      updatedAt: past,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("folders").doc("folder_1").set({
      userId: ALICE_UID,
      name: "Work",
      colorHex: "#1B3B5A",
      createdAt: past,
      updatedAt: past,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("notes").doc("note_1").set({
      userId: ALICE_UID,
      title: "Project Plan",
      content: "Offline-first sync test",
      folderId: "folder_1",
      colorHex: "#FFF8E7",
      coverStyle: "SOLID",
      noteType: "TEXT",
      pinned: true,
      favorite: false,
      locked: false,
      trashed: false,
      archived: false,
      tags: ["work", "plan"],
      version: 1,
      lastEditedBy: "Alice",
      localModifiedEpochMs: 1700000000,
      createdAt: past,
      updatedAt: past,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("notes").get()
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("notes").doc("note_1").update({
      title: "Project Plan v2",
      version: 2,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject ghost field / shadow update
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("notes").doc("note_1").update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject @DocumentId id key in payload
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("notes").doc("note_2").set({
      id: "note_2",
      userId: ALICE_UID,
      title: "Bad ID",
      content: "Test",
      noteType: "TEXT",
      pinned: false,
      favorite: false,
      locked: false,
      trashed: false,
      archived: false,
      version: 1,
      localModifiedEpochMs: 1000,
      createdAt: past,
      updatedAt: past,
    })
  );
});

test("Cross-user isolation blocks Bob from Alice's private notes and folders", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const past = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("notes").doc("alice_note").set({
      userId: ALICE_UID,
      title: "Secret",
      content: "Private",
      noteType: "TEXT",
      pinned: false,
      favorite: false,
      locked: false,
      trashed: false,
      archived: false,
      version: 1,
      localModifiedEpochMs: 1000,
      createdAt: past,
      updatedAt: past,
    })
  );

  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("notes").doc("alice_note").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("notes").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("notes").doc("alice_note").delete());
});

test("Shared notes enforce memberUids, allowEdit permissions, and owner-only revoke", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const past = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.collection("sharedNotes").doc("share_1").set({
      ownerId: ALICE_UID,
      ownerName: "Alice",
      title: "Team Agenda",
      content: "Item 1",
      allowEdit: true,
      memberUids: [ALICE_UID, BOB_UID],
      memberEmails: ["bob@example.com"],
      inviteCode: "INV-1234",
      lastEditedBy: "Alice",
      version: 1,
      createdAt: past,
      updatedAt: past,
    })
  );

  // Scoped query matches rule
  await assertSucceeds(
    bobDb.collection("sharedNotes").where("memberUids", "array-contains", BOB_UID).get()
  );

  // Unfiltered list fails
  await assertFails(bobDb.collection("sharedNotes").get());

  // Non-member Charlie cannot read
  await assertFails(charlieDb.collection("sharedNotes").doc("share_1").get());

  // Bob (editor) can update content, cannot revoke ownerId or change allowEdit
  await assertSucceeds(
    bobDb.collection("sharedNotes").doc("share_1").update({
      content: "Item 1 + Item 2",
      lastEditedBy: "Bob",
      version: 2,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(
    bobDb.collection("sharedNotes").doc("share_1").update({
      allowEdit: false,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Collaborator activity log works for members
  await assertSucceeds(
    bobDb.collection("sharedNotes").doc("share_1").collection("activity").doc("act_1").set({
      shareId: "share_1",
      ownerId: ALICE_UID,
      memberUids: [ALICE_UID, BOB_UID],
      actorUid: BOB_UID,
      actorName: "Bob",
      action: "Edited shared note",
      createdAt: new Date(Date.now() - 1000),
    })
  );

  // Owner Alice revokes Bob and sets allowEdit=false
  await assertSucceeds(
    aliceDb.collection("sharedNotes").doc("share_1").update({
      memberUids: [ALICE_UID],
      allowEdit: false,
      version: 3,
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(bobDb.collection("sharedNotes").doc("share_1").get());
});
