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

test("Unauthenticated users are denied all access", async () => {
  const unauth = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauth.collection(`users/${ALICE_UID}/memories`).get());
  await assertFails(
    unauth.doc(`users/${ALICE_UID}/tasks/task_1`).set({
      userId: ALICE_UID,
      title: "Hijack",
      type: "TASK",
      completed: false,
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Owner can create, update, list, and delete memories matching Kotlin payload", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 5000);

  await assertSucceeds(
    alice.doc(`users/${ALICE_UID}/memories/mem_1`).set({
      userId: ALICE_UID,
      key: "Bike Number",
      value: "TN 09 AB 1234",
      category: "PERSONAL",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(alice.collection(`users/${ALICE_UID}/memories`).get());

  await assertSucceeds(
    alice.doc(`users/${ALICE_UID}/memories/mem_1`).update({
      value: "TN 09 XY 9999",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject ghost field on create
  await assertFails(
    alice.doc(`users/${ALICE_UID}/memories/mem_2`).set({
      id: "mem_2",
      userId: ALICE_UID,
      key: "Bad",
      value: "Contains @DocumentId field",
      category: "PERSONAL",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Reject future timestamp
  await assertFails(
    alice.doc(`users/${ALICE_UID}/memories/mem_3`).set({
      userId: ALICE_UID,
      key: "Future",
      value: "Tampered clock",
      category: "PERSONAL",
      createdAt: new Date(Date.now() + 60000),
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  // Reject immutable createdAt modification
  await assertFails(
    alice.doc(`users/${ALICE_UID}/memories/mem_1`).update({
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  await assertSucceeds(alice.doc(`users/${ALICE_UID}/memories/mem_1`).delete());
});

test("Cross-user access is strictly blocked across all subcollections", async () => {
  const created = new Date(Date.now() - 5000);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().doc(`users/${BOB_UID}/tasks/task_bob`).set({
      userId: BOB_UID,
      title: "Bob secret task",
      type: "TASK",
      completed: false,
      createdAt: created,
      updatedAt: created,
    });
  });

  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertFails(alice.collection(`users/${BOB_UID}/tasks`).get());
  await assertFails(alice.doc(`users/${BOB_UID}/tasks/task_bob`).get());
  await assertFails(
    alice.doc(`users/${BOB_UID}/tasks/task_bob`).update({
      completed: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(alice.doc(`users/${BOB_UID}/tasks/task_bob`).delete());
});

test("Tasks, conversations, IoT nodes, and activity logs enforce schema and immutability", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 5000);

  await assertSucceeds(
    alice.doc(`users/${ALICE_UID}/tasks/t1`).set({
      userId: ALICE_UID,
      title: "Build voice workflow",
      type: "TASK",
      completed: false,
      createdAt: created,
      updatedAt: created,
    })
  );
  await assertSucceeds(
    alice.doc(`users/${ALICE_UID}/tasks/t1`).update({
      completed: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  await assertSucceeds(
    alice.doc(`users/${ALICE_UID}/iot_nodes/relay_1`).set({
      userId: ALICE_UID,
      name: "Relay CH-1 • Main Light",
      type: "LIGHT",
      channel: 1,
      active: false,
      endpointUrl: "",
      reading: "",
      createdAt: created,
      updatedAt: created,
    })
  );
  await assertSucceeds(
    alice.doc(`users/${ALICE_UID}/iot_nodes/relay_1`).update({
      active: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  await assertSucceeds(
    alice.doc(`users/${ALICE_UID}/conversations/msg_1`).set({
      userId: ALICE_UID,
      role: "USER",
      message: "Turn on flashlight",
      language: "EN",
      createdAt: created,
    })
  );
  // Conversations are immutable
  await assertFails(
    alice.doc(`users/${ALICE_UID}/conversations/msg_1`).update({
      message: "Edited",
    })
  );

  await assertSucceeds(
    alice.doc(`users/${ALICE_UID}/activity_logs/log_1`).set({
      userId: ALICE_UID,
      module: "DEVICE",
      action: "Flashlight ON",
      status: "OK",
      createdAt: created,
    })
  );
  // Activity logs are immutable
  await assertFails(
    alice.doc(`users/${ALICE_UID}/activity_logs/log_1`).update({
      status: "ERROR",
    })
  );

  // Scheduled briefing calls
  await assertSucceeds(
    alice.doc(`users/${ALICE_UID}/schedules/sched_1`).set({
      userId: ALICE_UID,
      label: "Morning Task Call",
      hour: 8,
      minute: 30,
      repeatDaily: true,
      enabled: true,
      createdAt: created,
      updatedAt: created,
    })
  );
  await assertSucceeds(
    alice.doc(`users/${ALICE_UID}/schedules/sched_1`).update({
      enabled: false,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  // Reject invalid hour
  await assertFails(
    alice.doc(`users/${ALICE_UID}/schedules/sched_bad`).set({
      userId: ALICE_UID,
      label: "Bad Hour",
      hour: 25,
      minute: 0,
      repeatDaily: true,
      enabled: true,
      createdAt: created,
      updatedAt: created,
    })
  );
  // Cross-user denial
  const bob = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(bob.doc(`users/${ALICE_UID}/schedules/sched_1`).get());
  await assertFails(bob.doc(`users/${ALICE_UID}/schedules/sched_1`).delete());
});
