@file:JsModule("firebase-admin/database")
@file:JsNonModule

package com.estemshan.functions

import kotlin.js.Promise

/**
 * Minimal Admin-SDK Realtime Database interop for the V1 account-deletion
 * callable (ADR 0004; owner ruling 2026-12-01 §6). Same doctrine as
 * FirebaseAdmin.kt: declare only what deletion uses, keep it typed so a wrong
 * call shape fails at compile time.
 *
 * Scope: voice signaling metadata only. The only node this module is ever
 * pointed at for a write is `voice/{roomId}/peers/{uid}` for the VERIFIED
 * uid. The database root, a room root, another uid's peer node, and every
 * match/ledger path are never read for deletion and never removed.
 *
 * Verified against the INSTALLED firebase-admin 13.10.0
 * (`@firebase/database-types` 1.0.22): `Database.ref(path?)`,
 * `Reference.child(path)`, `Reference.once(eventType)`, `Reference.remove()`,
 * `DataSnapshot.exists()` and `DataSnapshot.forEach(cb)` whose iterated child
 * carries `key`. `getDatabase()` resolves the runtime's default app, which
 * firebase-admin never initializes itself — the DB calls
 * [ensureDefaultAdminApp] before touching this surface.
 */
external fun getDatabase(): AdminDatabase

external interface AdminDatabase {
  fun ref(path: String): AdminDatabaseReference
}

external interface AdminDatabaseReference {
  fun child(path: String): AdminDatabaseReference
  fun once(eventType: String): Promise<AdminDataSnapshot>
  fun remove(): Promise<Any?>
}

external interface AdminDataSnapshot {
  /** Present on a child snapshot produced by [forEach]; null at a root read. */
  val key: String?
  fun exists(): Boolean
  fun forEach(action: (AdminDataSnapshot) -> Boolean?): Boolean
}
