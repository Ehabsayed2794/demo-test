@file:JsModule("firebase-admin/auth")
@file:JsNonModule

package com.estemshan.functions

import kotlin.js.Promise

/**
 * Minimal Admin-SDK Auth interop for the V1 account-deletion callable
 * (owner ruling 2026-12-01 §6). Same doctrine as FirebaseAdmin.kt: declare
 * only what deletion uses, and keep it typed so a wrong call shape fails at
 * compile time.
 *
 * `getAuth()` uses the runtime's default app, which firebase-admin never
 * initializes itself — the DB calls ensureDefaultAdminApp() before touching
 * this surface. Deleting the Auth identity is the LAST deletion step: once it
 * is gone the callable can no longer be reached, so every Firestore write
 * (including the claim) must already be committed.
 */
external fun getAuth(): AdminAuth

external interface AdminAuth {
  fun getUser(uid: String): Promise<Any?>
  fun deleteUser(uid: String): Promise<Any?>
}
