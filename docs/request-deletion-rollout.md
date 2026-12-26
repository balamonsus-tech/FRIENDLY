# Request deletion and contact actions

The requestor can delete their own request until the first recorded transaction. Responses do not prevent deletion. A recorded transaction prevents deletion even after repayment or closure. Call and Text open the phone's dialer or SMS composer for the lender; the app does not place calls, send texts, or share the requestor's contact details.

## Verification

1. Run `bash ./gradlew testDebugUnitTest assembleDebug` (Windows: `gradlew.bat testDebugUnitTest assembleDebug`).
2. From the repository root, run `npm --prefix functions install`, then `firebase emulators:exec --only firestore --project demo-friendly-delete "npm --prefix functions test"`. These tests use an isolated emulator project, not production.
3. On two updated phones in the same test group, verify the requestor can delete before recording, the other participant cannot delete, and recording on either phone removes the Delete option. Verify Call and Text for a lender with a phone number and the disabled state for a lender without one.

## Firebase rollout

1. Plan a coordinated update: old APKs will no longer be able to record **new** transactions once the updated rules are live. Existing records and repayment transitions are unchanged.
2. Deploy updated rules **before** enabling the callable, using `firebase deploy --only firestore:rules` against the intended project. The Android app's recording batch now writes a transaction marker to the same parent request that deletion locks. This blocks old clients from recording without that marker.
3. Once the rules deploy successfully, run `firebase deploy --only functions:deleteMoneyRequest` and distribute the updated APK. Do not deploy the callable by itself or roll back the rules while it is active.

The callable checks ownership, group membership, and both the request marker and the existing ledger, including legacy closed transactions. It deletes the request document and writes a server-only tombstone so the same ID cannot be recreated. The updated app no longer displays responses belonging to a deleted request. Legacy response documents and previously delivered notifications are not purged by this feature.
