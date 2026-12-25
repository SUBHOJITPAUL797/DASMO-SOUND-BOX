const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ADMIN_UID = "admin_uid_001";
const ADMIN_EMAIL = "subhojitpaul26042004@gmail.com";
const ALICE_UID = "alice_uid_123";
const BOB_UID = "bob_uid_456";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validUserPayload(uid, email, role = "USER", accessStatus = "ACTIVE") {
  const now = new Date(Date.now() - 2000);
  return {
    uid,
    email,
    displayName: "Test Merchant",
    deviceManufacturer: "Samsung",
    deviceModel: "SM-A546E",
    deviceBrand: "samsung",
    androidVersion: "14",
    sdkInt: 34,
    appVersionName: "1.0.13",
    appVersionCode: 14,
    locale: "en-IN",
    accessStatus,
    role,
    lockedFeatures: [],
    loginCount: 1,
    createdAt: now,
    lastSeenAt: now,
    updatedAt: now,
  };
}

function validReleaseConfig(adminEmail = ADMIN_EMAIL) {
  return {
    latestVersionCode: 15,
    latestVersionName: "1.0.14",
    minSupportedVersionCode: 14,
    forceUpdateEnabled: true,
    appEnabled: true,
    discontinuedVersions: [10, 11],
    updateTitle: "Update Available",
    updateMessage: "Please update to the latest version to continue.",
    shareUrl: "https://github.com/SUBHOJITPAUL797/DASMO-SOUND-BOX/releases/latest",
    apkDownloadUrl: "https://github.com/SUBHOJITPAUL797/DASMO-SOUND-BOX/releases/latest",
    updatedBy: adminEmail,
    updatedAt: new Date(Date.now() - 1000),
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
  if (testEnv) await testEnv.cleanup();
});

beforeEach(async () => {
  if (testEnv) await testEnv.clearFirestore();
});

test("Unauthenticated user is denied all reads and writes", async () => {
  const db = testEnv.unauthenticatedContext().firestore();
  await assertFails(db.collection("users").doc(ALICE_UID).get());
  await assertFails(db.collection("users").get());
  await assertFails(db.collection("app_config").doc("release").get());
  await assertFails(db.collection("users").doc(ALICE_UID).set(validUserPayload(ALICE_UID, "alice@example.com")));
});

test("Regular user can register own ACTIVE USER doc and update device telemetry, but cannot self-escalate or self-unban", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, { email: "alice@example.com", email_verified: true }).firestore();
  const payload = validUserPayload(ALICE_UID, "alice@example.com");

  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).set(payload));
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).get());

  // Allowed telemetry update
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).update({
    appVersionCode: 15,
    appVersionName: "1.0.14",
    loginCount: 2,
    lastSeenAt: new Date(Date.now() - 500),
    updatedAt: new Date(Date.now() - 500),
  }));

  // Cannot escalate role to ADMIN
  await assertFails(aliceDb.collection("users").doc(ALICE_UID).update({
    role: "ADMIN",
    updatedAt: new Date(Date.now() - 500),
  }));

  // Cannot lock/unlock own features
  await assertFails(aliceDb.collection("users").doc(ALICE_UID).update({
    lockedFeatures: ["kiosk_mode"],
    updatedAt: new Date(Date.now() - 500),
  }));

  // Cannot create doc as ADMIN or with extra ghost field
  await assertFails(aliceDb.collection("users").doc("evil").set(validUserPayload("evil", "evil@example.com", "ADMIN")));
  await assertFails(aliceDb.collection("users").doc(BOB_UID).set({ ...validUserPayload(BOB_UID, "b@example.com"), ghost: true }));

  // Cannot spoof future timestamp
  await assertFails(aliceDb.collection("users").doc(ALICE_UID).update({
    updatedAt: new Date(Date.now() + 120000),
  }));
});

test("Regular user cannot list users or read another user's profile or unban self", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("users").doc(BOB_UID).set(validUserPayload(BOB_UID, "bob@example.com", "USER", "BLOCKED"));
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID, { email: "alice@example.com", email_verified: true }).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID, { email: "bob@example.com", email_verified: true }).firestore();

  await assertFails(aliceDb.collection("users").get());
  await assertFails(aliceDb.collection("users").doc(BOB_UID).get());
  await assertFails(bobDb.collection("users").doc(BOB_UID).update({
    accessStatus: "ACTIVE",
    updatedAt: new Date(Date.now() - 500),
  }));
});

test("Spoofed unverified admin email is rejected for admin actions", async () => {
  const spoofDb = testEnv.authenticatedContext("spoof_uid", { email: ADMIN_EMAIL, email_verified: false }).firestore();
  await assertFails(spoofDb.collection("users").get());
  await assertFails(spoofDb.collection("app_config").doc("release").set(validReleaseConfig()));
});

test("Verified admin can list users, block/unblock, lock features, and manage release config", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("users").doc(ALICE_UID).set(validUserPayload(ALICE_UID, "alice@example.com"));
  });

  const adminDb = testEnv.authenticatedContext(ADMIN_UID, { email: ADMIN_EMAIL, email_verified: true }).firestore();

  // Admin creates own doc with ADMIN role
  await assertSucceeds(adminDb.collection("users").doc(ADMIN_UID).set(validUserPayload(ADMIN_UID, ADMIN_EMAIL, "ADMIN")));
  // Admin lists users
  await assertSucceeds(adminDb.collection("users").get());
  // Admin bans Alice and locks a feature
  await assertSucceeds(adminDb.collection("users").doc(ALICE_UID).update({
    accessStatus: "BLOCKED",
    blockedReason: "Policy violation",
    lockedFeatures: ["kiosk_mode", "analytics_export"],
    updatedAt: new Date(Date.now() - 500),
  }));
  // Admin publishes release config
  await assertSucceeds(adminDb.collection("app_config").doc("release").set(validReleaseConfig()));

  // Regular user can read release config (get) but cannot modify or list
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, { email: "alice@example.com", email_verified: true }).firestore();
  await assertSucceeds(aliceDb.collection("app_config").doc("release").get());
  await assertFails(aliceDb.collection("app_config").get());
  await assertFails(aliceDb.collection("app_config").doc("release").update({ forceUpdateEnabled: false, updatedAt: new Date(Date.now() - 500) }));
});

test("Session logs and share events enforce owner isolation and admin oversight", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, { email: "alice@example.com", email_verified: true }).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID, { email: "bob@example.com", email_verified: true }).firestore();
  const adminDb = testEnv.authenticatedContext(ADMIN_UID, { email: ADMIN_EMAIL, email_verified: true }).firestore();

  const sessionPayload = {
    userId: ALICE_UID,
    email: "alice@example.com",
    deviceSummary: "Samsung SM-A546E",
    deviceModel: "SM-A546E",
    androidVersion: "14",
    sdkInt: 34,
    appVersionName: "1.0.13",
    appVersionCode: 14,
    eventType: "SIGN_IN",
    createdAt: new Date(Date.now() - 500),
  };

  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("sessions").doc("sess_1").set(sessionPayload));
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("sessions").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("sessions").get());
  await assertSucceeds(adminDb.collection("users").doc(ALICE_UID).collection("sessions").get());

  const sharePayload = {
    userId: ALICE_UID,
    email: "alice@example.com",
    shareMethod: "APK",
    appVersionName: "1.0.13",
    appVersionCode: 14,
    createdAt: new Date(Date.now() - 500),
  };
  await assertSucceeds(aliceDb.collection("share_events").doc("evt_1").set(sharePayload));
  await assertSucceeds(aliceDb.collection("share_events").where("userId", "==", ALICE_UID).get());
  await assertFails(aliceDb.collection("share_events").get());
  await assertSucceeds(adminDb.collection("share_events").get());
});
