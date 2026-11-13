/**
 * Optional: push a dose event to the watcher phone the moment it is logged.
 *
 * This is a latency optimisation, not the alerting mechanism. The watcher phone holds the
 * schedule and runs its own exact alarm at T+delay; when that fires it reads its local cache,
 * then queries Firestore once, and only then alerts. With this function deployed the cache is
 * usually already warm, so the alert is instant and costs no read.
 *
 * Deploying Cloud Functions needs the Blaze plan. Everything in the app works without it.
 *
 *   cd functions && npm install && npx firebase deploy --only functions
 */
const { onDocumentWritten } = require("firebase-functions/v2/firestore");
const { initializeApp } = require("firebase-admin/app");
const { getFirestore } = require("firebase-admin/firestore");
const { getMessaging } = require("firebase-admin/messaging");

initializeApp();

// Mirrors the app's allow-list. Anything not named here is not forwarded, so a future field
// cannot start flowing to a device by accident.
const FORWARDED_FIELDS = [
  "id",
  "slotId",
  "scheduledAt",
  "loggedAt",
  "status",
  "reason",
  "reasonNote",
  "hardDeadlineAt",
  "homeArrivalAt",
  "deviceTime",
  "lateMinutes",
  "summary",
];

exports.relayDoseEvent = onDocumentWritten(
  "households/{householdId}/events/{eventId}",
  async (event) => {
    const after = event.data?.after?.data();
    if (!after) return;

    const householdId = event.params.householdId;
    const db = getFirestore();

    const household = await db.doc(`households/${householdId}`).get();
    const watcherUid = household.get("watcherUid");
    if (!watcherUid) return;

    const device = await db.doc(`households/${householdId}/devices/${watcherUid}`).get();
    const token = device.get("fcmToken");
    if (!token) return;

    const data = {};
    for (const field of FORWARDED_FIELDS) {
      const value = after[field];
      if (value !== undefined && value !== null) data[field] = String(value);
    }

    await getMessaging().send({
      token,
      // Data-only: the app decides what to show, so a push never produces a notification that
      // contradicts what the watcher's own timer knows.
      data,
      android: { priority: "high" },
    });
  }
);
