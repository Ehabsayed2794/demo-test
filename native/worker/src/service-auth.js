// Service-to-service auth for the D6 substrate routes.
//
// These routes are NOT Firebase callables: no user id token may authorize
// them, and they never create a user principal. The caller is a trusted
// server component (the match-creation trigger for /rpc/seedProfiles, the
// scheduled apply-leg for /call/exportEvents + /call/ackEvents).
//
// Chosen mechanism (design note option 1, reversible): one shared secret in
// the Worker env — SEED_SERVICE_TOKEN, reused by the apply-leg as decision 4
// of Stage0_O06_Export_Leg_Design.md recommends. The owner has NOT approved a
// provisioning or rotation policy; until then the Worker is fail-closed:
//   - no configured secret  -> every service request is refused;
//   - a missing/wrong token -> refused before the body is read or any DO/D1
//     hop happens.
//
// The secret is compared through SHA-256 digests so neither its length nor
// a matching prefix is observable through timing. The value is never logged
// and never echoed in an error.
//
// If the owner later picks the service-account-through-verifier option
// (design option 2), `createWorker({ verifyServiceToken })` accepts an
// injected verifier with the same `(token) -> truthy | null` contract; no
// route code changes.

export const SERVICE_TOKEN_ENV = "SEED_SERVICE_TOKEN";

/**
 * Constant-time-enough string equality: both inputs are hashed (SHA-256) and
 * the digests are compared byte by byte without early exit. Hash comparison
 * hides the input length; the digest length is fixed.
 */
export async function serviceTokenMatches(provided, expected) {
  if (typeof provided !== "string" || provided.length === 0) {
    return false;
  }
  if (typeof expected !== "string" || expected.length === 0) {
    // Fail closed: an unconfigured deployment authenticates nobody.
    return false;
  }
  const encoder = new TextEncoder();
  const [left, right] = await Promise.all([
    crypto.subtle.digest("SHA-256", encoder.encode(provided)),
    crypto.subtle.digest("SHA-256", encoder.encode(expected)),
  ]);
  const a = new Uint8Array(left);
  const b = new Uint8Array(right);
  let diff = 0;
  for (let index = 0; index < a.length; index += 1) {
    diff |= a[index] ^ b[index];
  }
  return diff === 0;
}

/**
 * The production verifier, built per request from the Worker env (workerd
 * passes a fresh env object per fetch, so the secret is never cached across
 * deployments). A missing secret yields a verifier that denies everything.
 */
export function serviceVerifierForEnv(env) {
  const expected = env?.[SERVICE_TOKEN_ENV];
  return async (token) => serviceTokenMatches(token, expected);
}
