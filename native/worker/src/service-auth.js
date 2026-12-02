// Service-to-service auth for the D6 substrate routes (owner ruling 2026-12-02,
// design option 2 of Stage0_O06_Profile_Snapshot_Design.md §"The auth question").
//
// These routes are NOT Firebase callables: no user id token may authorize them,
// and they never create a user principal. The caller is a trusted server
// component (the match-creation trigger for /rpc/seedProfiles, the scheduled
// apply-leg for /call/exportEvents + /call/ackEvents).
//
// There is NO static shared secret. The caller presents a Firebase ID token
// minted for a dedicated service account. The Worker verifies it with the SAME
// verifier the callables already use (RS256 / JWKS / issuer / audience / exp)
// and then pins the verified subject to an explicit allow-list. A leaked token
// for any other identity cannot forge a profile; rotating the service account
// is an env change, not a shared-secret rotation.
//
// Fail closed:
//   - no injected/production verifier -> every request refused;
//   - no SERVICE_IDENTITY_SUBJECTS allow-list -> every request refused;
//   - verifier throws (JWKS unreachable) -> the error propagates so dispatch
//     can answer 503 UNAVAILABLE, never 401 and never a bare 500.
// No token, subject, uid or payload is ever logged or echoed in an error.

export const SERVICE_SUBJECTS_ENV = "SERVICE_IDENTITY_SUBJECTS";

/** Comma-separated allow-list of verified `sub` values (service-account uids). */
export function parseServiceSubjects(env) {
  const raw = env?.[SERVICE_SUBJECTS_ENV];
  if (typeof raw !== "string" || raw.trim().length === 0) return [];
  return raw
    .split(",")
    .map((value) => value.trim())
    .filter((value) => value.length > 0);
}

/**
 * Wrap a Firebase-ID-token verifier with a subject allow-list.
 * `verifyToken` returns `{ uid }` (the token's `sub`) or null — the same shape
 * the callable verifier already returns.
 */
export function serviceVerifierForEnv(env, verifyToken) {
  const subjects = parseServiceSubjects(env);
  if (typeof verifyToken !== "function" || subjects.length === 0) {
    return async () => null;
  }
  return async (token) => {
    const auth = await verifyToken(token);
    if (!auth || typeof auth.uid !== "string") return null;
    return subjects.includes(auth.uid) ? auth : null;
  };
}
