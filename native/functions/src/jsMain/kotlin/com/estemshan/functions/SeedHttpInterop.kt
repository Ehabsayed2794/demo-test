package com.estemshan.functions.seedhttp

import kotlin.js.Promise

/**
 * Node 22's global `fetch`, declared without a JsModule so Kotlin/JS emits a
 * direct reference to the global. No extra npm dependency is introduced: the
 * seed leg needs one HTTPS POST to the Auth REST endpoint and one to the Worker.
 */
external fun fetch(url: String, init: Any? = definedExternally): Promise<SeedHttpResponse>

external interface SeedHttpResponse {
  val ok: Boolean
  val status: Int
  fun json(): Promise<dynamic>
}
