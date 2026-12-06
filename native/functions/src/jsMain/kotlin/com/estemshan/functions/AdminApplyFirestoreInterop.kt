@file:JsModule("firebase-admin/firestore")
@file:JsNonModule

package com.estemshan.functions.applyleg

import kotlin.js.Promise

/**
 * The one Admin-SDK Firestore surface the D6 apply leg needs: a field-level
 * batched `update()` on `players/{uid}`.
 *
 * It lives in its own package because `com.estemshan.functions` already
 * declares `getFirestore(): FirestoreDb` in `FirebaseAdmin.kt`, and two
 * external functions with the same name and package would be conflicting
 * overloads. The JS module is the same one both files import; the Kotlin names
 * differ. Same doctrine as the other Admin interop files: declare only what
 * this leg uses, keep it typed so a wrong call shape fails at compile time.
 *
 * `update` (never `set`) is deliberate: it is the SDK's field-level merge,
 * so a profile's unrelated fields are never erased by a folded write.
 * Verified against the installed firebase-admin 13.10.0:
 * `Firestore.batch()`, `WriteBatch.update(documentRef, data)` and
 * `WriteBatch.commit()`.
 */
external fun getFirestore(): ApplyFirestoreDb

external interface ApplyFirestoreDb {
  fun collection(path: String): ApplyCollectionRef
  fun batch(): ApplyWriteBatch
}

external interface ApplyCollectionRef {
  fun doc(id: String): ApplyDocRef
}

external interface ApplyDocRef

external interface ApplyWriteBatch {
  fun update(ref: ApplyDocRef, data: Any?)
  fun commit(): Promise<Any?>
}
