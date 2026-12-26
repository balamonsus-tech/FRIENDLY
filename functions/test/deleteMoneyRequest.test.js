const { after, before, beforeEach, test } = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const { initializeTestEnvironment, assertFails, assertSucceeds } = require("@firebase/rules-unit-testing");
const { deleteDoc, doc, setDoc, updateDoc, writeBatch } = require("firebase/firestore");
const { initializeApp, deleteApp } = require("firebase-admin/app");
const { getFirestore } = require("firebase-admin/firestore");
const { createDeleteMoneyRequest } = require("../deleteMoneyRequest");

const projectId = "demo-friendly-delete";
const root = "groups/group1";
const requestPath = root + "/requests/request1";
const offerPath = root + "/offers/offer1";
const loanPath = root + "/transactions/loan1";
const deletedPath = root + "/deletedRequests/request1";
const requestData = {
  id: "request1", groupId: "group1", requestorId: "owner",
  amount: 100, currency: "USD", dateNeededMillis: 100, dateReturnMillis: 200,
  type: "ORDINARY", note: "", createdAtMillis: 50,
};
const offerData = {
  id: "offer1", requestId: "request1", groupId: "group1",
  lenderId: "lender", lenderName: "Lender", lenderPhone: "", lenderEmail: "",
  amount: 100, currency: "USD", dateCanLendMillis: 100,
  datePaybackNeededMillis: 200, note: "", createdAtMillis: 60,
};
const loanData = {
  id: "loan1", requestId: "request1", offerId: "offer1", groupId: "group1",
  lenderId: "lender", lenderName: "Lender", amount: 100, currency: "USD",
  dateGivenMillis: 100, expectedReturnDateMillis: 200, note: "",
  status: "ACTIVE_LOAN", repaidDateMillis: null, repaidNote: "",
  createdAtMillis: 100, closedAtMillis: null,
};

let env, app, db, remove;
const client = (uid) => env.authenticatedContext(uid).firestore();
const invoke = (uid) => remove({
  auth: uid ? { uid } : undefined,
  data: { groupId: "group1", requestId: "request1" },
});

function record(clientDb, data = loanData) {
  const batch = writeBatch(clientDb);
  batch.update(doc(clientDb, requestPath), { recordedTransactionId: "loan1" });
  batch.set(doc(clientDb, loanPath), data);
  batch.set(doc(clientDb, "users/owner/notifications/notice1"), {
    id: "notice1", recipientId: "owner", senderId: "lender", groupId: "group1",
    requestId: "request1", transactionId: "loan1", kind: "TRANSACTION_RECORDED",
    title: "Transaction recorded", body: "A transaction was recorded.",
    isRead: false, createdAtMillis: 100,
  });
  return batch.commit();
}

before(async () => {
  assert.ok(process.env.FIRESTORE_EMULATOR_HOST, "Run this suite against the Firestore emulator");
  env = await initializeTestEnvironment({
    projectId,
    firestore: { rules: fs.readFileSync(path.resolve(__dirname, "../../firestore.rules"), "utf8") },
  });
  app = initializeApp({ projectId });
  db = getFirestore(app);
  remove = createDeleteMoneyRequest(db);
});

beforeEach(async () => {
  await env.clearFirestore();
  await Promise.all([
    db.doc(root).set({ memberIds: ["owner", "lender"] }),
    db.doc(requestPath).set(requestData),
    db.doc(offerPath).set(offerData),
  ]);
});

after(async () => {
  if (env) await env.cleanup();
  if (app) await deleteApp(app);
});

test("owner can delete after a response; direct delete, recreation and later writes fail", async () => {
  await assertSucceeds(setDoc(doc(client("owner"), root + "/requests/request2"), { ...requestData, id: "request2" }));
  await assertSucceeds(setDoc(doc(client("lender"), root + "/offers/offer2"), { ...offerData, id: "offer2" }));
  await assertFails(deleteDoc(doc(client("owner"), requestPath)));
  assert.deepEqual(await invoke("owner"), { deleted: true });
  assert.deepEqual(await invoke("owner"), { deleted: true });
  assert.equal((await db.doc(requestPath).get()).exists, false);
  assert.equal((await db.doc(deletedPath).get()).exists, true);
  await assertFails(setDoc(doc(client("owner"), requestPath), requestData));
  await assertFails(setDoc(doc(client("lender"), root + "/offers/offer3"), { ...offerData, id: "offer3" }));
  await assertFails(record(client("lender")));
});

test("anonymous users, non-members and other members cannot delete", async () => {
  await assert.rejects(invoke(null), { code: "unauthenticated" });
  await assert.rejects(invoke("outsider"), { code: "permission-denied" });
  await assert.rejects(invoke("lender"), { code: "permission-denied" });
  assert.equal((await db.doc(requestPath).get()).exists, true);
});

test("recording must be a paired, correctly linked write and prevents deletion", async () => {
  const lender = client("lender");
  await assertFails(setDoc(doc(lender, loanPath), loanData));
  await assertFails(updateDoc(doc(lender, requestPath), { recordedTransactionId: "loan1" }));
  await assertFails(record(lender, { ...loanData, requestId: "otherRequest" }));
  await db.doc(offerPath).update({ requestId: "otherRequest" });
  await assertFails(record(lender));
  await db.doc(offerPath).update({ requestId: "request1" });
  await assertSucceeds(record(lender));
  await assertFails(updateDoc(doc(client("owner"), requestPath), { recordedTransactionId: "" }));
  await assert.rejects(invoke("owner"), { code: "failed-precondition" });
});

test("a legacy closed loan without a request marker still prevents deletion", async () => {
  await db.doc(loanPath).set({ ...loanData, status: "CLOSED", repaidDateMillis: 180, closedAtMillis: 190 });
  await assert.rejects(invoke("owner"), { code: "failed-precondition" });
  assert.equal((await db.doc(requestPath).get()).exists, true);
});

test("concurrent recording and deletion cannot both succeed", async () => {
  const [del, rec] = await Promise.allSettled([invoke("owner"), record(client("lender"))]);
  assert.notEqual(del.status, rec.status);
  const [request, loan, deletion] = await db.getAll(db.doc(requestPath), db.doc(loanPath), db.doc(deletedPath));
  assert.equal(loan.exists, request.exists);
  assert.notEqual(loan.exists, deletion.exists);
});
