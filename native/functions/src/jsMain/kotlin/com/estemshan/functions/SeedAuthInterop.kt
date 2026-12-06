@file:JsModule("firebase-admin/auth")
@file:JsNonModule

package com.estemshan.functions.seedauth

import kotlin.js.Promise

/**
 * The one Admin-Auth call the D6 seed leg needs: mint a Firebase CUSTOM token
 * for the dedicated service-account uid. It is exchanged for a real Firebase
 * ID token through the Auth REST endpoint (see `SeedAdapters.kt`) before it is
 * sent to the Worker — the Worker's verifier accepts ID tokens, not custom
 * tokens.
 *
 * This declaration lives in its own package on purpose: `:functions` already
 * declares `getAuth(): AdminAuth` in `com.estemshan.functions`, and two external
 * functions with the same name and package would be conflicting overloads.
 * The JS module is the same one both files import; the Kotlin names differ.
 */
external fun getAuth(): SeedAdminAuth

external interface SeedAdminAuth {
  fun createCustomToken(uid: String): Promise<String>
}
