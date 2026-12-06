@file:JsModule("firebase-functions/v2/firestore")
@file:JsNonModule

package com.estemshan.functions

/**
 * Minimal interop for the second-generation Firestore trigger used by the D6
 * seed leg. Only the one trigger factory the seed needs is declared here,
 * following the same "type the call shape" doctrine as [onCall] and
 * [onSchedule]: a wrong handler signature fails at compile time instead of
 * surfacing as an `undefined is not a function` when the first match is created.
 *
 * `onDocumentCreated` is a top-level export of `firebase-functions/v2/firestore`,
 * so it is declared as a top-level external fun — a namespace-member form would
 * compile to a member access on an object the module does not export.
 */
external fun onDocumentCreated(
  document: String,
  handler: (FirestoreCreatedEvent) -> Any?,
): dynamic

/** The event a `matches/{matchId}` creation trigger receives. */
external interface FirestoreCreatedEvent {
  /** Wildcard bindings from the document pattern — `matchId` here. */
  val params: FirestoreEventParams

  /** The newly created document snapshot. */
  val data: FirestoreTriggerSnapshot
}

external interface FirestoreEventParams {
  val matchId: String
}

external interface FirestoreTriggerSnapshot {
  /** The created document's fields as a plain JS object. */
  fun data(): Any?
}
