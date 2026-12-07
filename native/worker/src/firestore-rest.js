// Firestore account-state writes from the Worker (ADR 0003's open gap:
// "The settlement path's Firestore writes must be re-expressed: the Admin SDK
// runs on Node.js today, and Workers has a different Admin SDK surface").
//
// This is the privileged REST path to `players/{uid}`. firestore.rules lets a
// client change only displayName/avatarInitial/lastSeenAt/currentRoomId/
// currentMatchId; rp/tier/... are reachable only through a caller holding a
// Google service-account credential. The credential comes from Worker Secrets,
// never from this repo, and is used solely to mint a short-lived OAuth2 token
// with the `datastore` scope.
//
// HARD RULES:
//   - No uid, email, token, path, payload value or response body is logged.
//     Only HTTP method/status and token-issue events are emitted, as counts.
//   - `patchFields` accepts ONLY the 13 ranked-progression fields, and `fields`
//     must match `updateMask` exactly. A client-invisible field such as
//     displayName can never be written through this seam.
//   - Tokens are cached for ~50 min and refreshed once on a 401. No network,
//     clock or crypto access happens without an injected credential.
//
// Injectable `fetchImpl`, `now`, `cryptoObj` and `log` keep the unit tests fully
// hermetic: no socket, no real credential, no filesystem access.

const OAUTH_TOKEN_URL = "https://oauth2.googleapis.com/token";
const DATASTORE_SCOPE = "https://www.googleapis.com/auth/datastore";
const FIRESTORE_V1 = "https://firestore.googleapis.com/v1";
const TOKEN_TTL_MS = 50 * 60 * 1000;
const TOKEN_SKEW_MS = 60 * 1000;

/**
 * The ranked-progression contract fields — the exact list in
 * `SettlementDb.writeProfile`'s doc comment. No other field may ever be
 * included in an `updateMask` from this module.
 */
export const FOLDED_FIELDS = Object.freeze([
  "rp",
  "tier",
  "division",
  "demotionShield",
  "highestRankTier",
  "highestRankDivision",
  "seasonId",
  "placementState",
  "rankedGamesPlayed",
  "rankedKingCount",
  "rankedSecondCount",
  "rankedThirdCount",
  "rankedKozCount",
]);

const FOLDED_FIELD_SET = new Set(FOLDED_FIELDS);

function bytesToBase64Url(bytes) {
  let binary = "";
  for (const byte of bytes) binary += String.fromCharCode(byte);
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

function segment(value) {
  return bytesToBase64Url(new TextEncoder().encode(JSON.stringify(value)));
}

function privateKeyToDer(pem) {
  if (typeof pem !== "string") {
    throw new Error("firestoreRest: a service-account credential is required.");
  }
  const base64 = pem
    .replace(/-----BEGIN PRIVATE KEY-----/g, "")
    .replace(/-----END PRIVATE KEY-----/g, "")
    .replace(/\s+/g, "");
  if (base64.length === 0) {
    throw new Error("firestoreRest: the credential has no private key.");
  }
  const binary = atob(base64);
  const der = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i += 1) der[i] = binary.charCodeAt(i);
  return der;
}

function assertPath(path) {
  if (
    typeof path !== "string" ||
    path.length === 0 ||
    path.startsWith("/") ||
    path.endsWith("/") ||
    /[?#\s]/.test(path) ||
    path.split("/").some((part) => part === "" || part === "." || part === "..")
  ) {
    throw new Error("firestoreRest: invalid document path.");
  }
}

function toFirestoreValue(value) {
  if (value === null || value === undefined) return { nullValue: null };
  if (typeof value === "string") return { stringValue: value };
  if (typeof value === "boolean") return { booleanValue: value };
  if (typeof value === "number") {
    if (!Number.isFinite(value)) {
      throw new Error("firestoreRest: a field value is not finite.");
    }
    return Number.isInteger(value)
      ? { integerValue: String(value) }
      : { doubleValue: value };
  }
  if (Array.isArray(value)) {
    return { arrayValue: { values: value.map(toFirestoreValue) } };
  }
  if (typeof value === "object") {
    const fields = {};
    for (const [key, child] of Object.entries(value)) {
      fields[key] = toFirestoreValue(child);
    }
    return { mapValue: { fields } };
  }
  throw new Error("firestoreRest: unsupported field value type.");
}

/**
 * Builds the privileged REST facade. Missing credential, project or WebCrypto
 * support throws at construction, so a deployment without the Secret fails
 * closed before any outbound request is possible.
 */
export function createFirestoreRest({
  fetchImpl = fetch,
  now = Date.now,
  cryptoObj = globalThis.crypto,
  serviceAccountJson,
  projectId,
  log = () => {},
} = {}) {
  const account =
    typeof serviceAccountJson === "string"
      ? JSON.parse(serviceAccountJson)
      : serviceAccountJson;
  if (
    !account ||
    typeof account.client_email !== "string" ||
    account.client_email.length === 0 ||
    typeof account.private_key !== "string"
  ) {
    throw new Error("firestoreRest: a service-account credential is required.");
  }
  const resolvedProjectId =
    typeof projectId === "string" && projectId.length > 0
      ? projectId
      : account.project_id;
  if (typeof resolvedProjectId !== "string" || resolvedProjectId.length === 0) {
    throw new Error("firestoreRest: a project id is required.");
  }
  if (
    typeof fetchImpl !== "function" ||
    !cryptoObj ||
    typeof cryptoObj.subtle?.importKey !== "function" ||
    typeof cryptoObj.subtle?.sign !== "function"
  ) {
    throw new Error("firestoreRest: WebCrypto and fetch are required.");
  }

  const documentsUrl = `${FIRESTORE_V1}/projects/${encodeURIComponent(
    resolvedProjectId,
  )}/databases/(default)/documents`;
  let signingKeyPromise = null;
  let cachedToken = null;

  async function signingKey() {
    if (!signingKeyPromise) {
      signingKeyPromise = cryptoObj.subtle.importKey(
        "pkcs8",
        privateKeyToDer(account.private_key),
        { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
        false,
        ["sign"],
      );
    }
    return signingKeyPromise;
  }

  async function signedAssertion() {
    const issued = Math.floor(now() / 1000);
    const header = { alg: "RS256", typ: "JWT" };
    if (
      typeof account.private_key_id === "string" &&
      account.private_key_id.length > 0
    ) {
      header.kid = account.private_key_id;
    }
    const claims = {
      iss: account.client_email,
      scope: DATASTORE_SCOPE,
      aud: OAUTH_TOKEN_URL,
      iat: issued,
      exp: issued + 3600,
    };
    const signingInput = `${segment(header)}.${segment(claims)}`;
    const signature = await cryptoObj.subtle.sign(
      { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
      await signingKey(),
      new TextEncoder().encode(signingInput),
    );
    return `${signingInput}.${bytesToBase64Url(new Uint8Array(signature))}`;
  }

  async function accessToken({ force = false } = {}) {
    if (!force && cachedToken && now() < cachedToken.expiresAt) {
      return cachedToken.token;
    }
    const assertion = await signedAssertion();
    const response = await fetchImpl(OAUTH_TOKEN_URL, {
      method: "POST",
      headers: { "content-type": "application/x-www-form-urlencoded" },
      body:
        "grant_type=urn%3Aietf%3Aparams%3Aoauth%3Agrant-type%3Ajwt-bearer" +
        `&assertion=${encodeURIComponent(assertion)}`,
    });
    if (!response.ok) {
      throw new Error(
        `firestoreRest: token exchange failed (${response.status}).`,
      );
    }
    const body = await response.json();
    if (typeof body?.access_token !== "string" || body.access_token.length === 0) {
      throw new Error("firestoreRest: token exchange returned no token.");
    }
    const seconds = Number(body.expires_in);
    const lifetime =
      Number.isFinite(seconds) && seconds > 0
        ? Math.min(seconds * 1000, TOKEN_TTL_MS)
        : TOKEN_TTL_MS;
    cachedToken = {
      token: body.access_token,
      expiresAt: now() + Math.max(1000, lifetime - TOKEN_SKEW_MS),
    };
    log({ event: "firestore_rest_token", issued: 1 });
    return cachedToken.token;
  }

  /** One Firestore request, with a single refresh-and-retry on 401. */
  async function request(method, url, body) {
    const send = async (token) => {
      const headers = { authorization: `Bearer ${token}` };
      const init = { method, headers };
      if (body !== undefined) {
        headers["content-type"] = "application/json";
        init.body = JSON.stringify(body);
      }
      const response = await fetchImpl(url, init);
      // method/status are counts only — the URL carries the uid and the body
      // carries the values, neither of which may ever reach a log line.
      log({ event: "firestore_rest_http", method, status: response.status });
      return response;
    };

    const token = await accessToken();
    let response = await send(token);
    if (response.status === 401) {
      cachedToken = null;
      response = await send(await accessToken({ force: true }));
    }
    return response;
  }

  function documentUrl(path) {
    assertPath(path);
    return `${documentsUrl}/${path.split("/").map(encodeURIComponent).join("/")}`;
  }

  async function readDoc(path) {
    const response = await request("GET", documentUrl(path));
    if (response.status === 404) return null;
    if (!response.ok) {
      throw new Error(`firestoreRest: read failed (${response.status}).`);
    }
    return response.json();
  }

  function matchDocuments(rows) {
    if (!Array.isArray(rows)) {
      throw new Error("firestoreRest: query returned an unreadable page.");
    }
    return rows
      .filter((row) => row && row.document)
      .map((row) => ({
        name: row.document.name,
        fields: row.document.fields ?? {},
      }));
  }

  async function queryMatchesCreatedAfter(isoTime, limit = 100) {
    if (typeof isoTime !== "string" || Number.isNaN(Date.parse(isoTime))) {
      throw new Error("firestoreRest: invalid createdAt cursor.");
    }
    if (!Number.isInteger(limit) || limit < 1 || limit > 500) {
      throw new Error("firestoreRest: invalid query limit.");
    }
    const structuredQuery = {
      from: [{ collectionId: "matches" }],
      where: {
        fieldFilter: {
          field: { fieldPath: "createdAt" },
          op: "GREATER_THAN",
          value: { timestampValue: isoTime },
        },
      },
      orderBy: [
        { field: { fieldPath: "createdAt" }, direction: "ASCENDING" },
      ],
      limit,
    };
    const response = await request("POST", `${documentsUrl}:runQuery`, {
      structuredQuery,
    });
    if (!response.ok) {
      throw new Error(`firestoreRest: query failed (${response.status}).`);
    }
    return matchDocuments(await response.json());
  }

  /**
   * The ingestion leg's bounded look-back query: the SAME window shape as
   * `queryMatchesCreatedAfter`, with a server-side `status == "complete"`
   * equality filter added. In-progress matches are never returned, so the
   * match poll cannot even read a converged snapshot of a running game.
   * The composite filter and the page cap are the only differences.
   */
  async function queryCompletedMatchesCreatedAfter(isoTime, limit = 100) {
    if (typeof isoTime !== "string" || Number.isNaN(Date.parse(isoTime))) {
      throw new Error("firestoreRest: invalid createdAt cursor.");
    }
    if (!Number.isInteger(limit) || limit < 1 || limit > 500) {
      throw new Error("firestoreRest: invalid query limit.");
    }
    const structuredQuery = {
      from: [{ collectionId: "matches" }],
      where: {
        compositeFilter: {
          op: "AND",
          filters: [
            {
              fieldFilter: {
                field: { fieldPath: "createdAt" },
                op: "GREATER_THAN",
                value: { timestampValue: isoTime },
              },
            },
            {
              fieldFilter: {
                field: { fieldPath: "status" },
                op: "EQUAL",
                value: { stringValue: "complete" },
              },
            },
          ],
        },
      },
      orderBy: [
        { field: { fieldPath: "createdAt" }, direction: "ASCENDING" },
      ],
      limit,
    };
    const response = await request("POST", `${documentsUrl}:runQuery`, {
      structuredQuery,
    });
    if (!response.ok) {
      throw new Error(`firestoreRest: completed-matches query failed (${response.status}).`);
    }
    return matchDocuments(await response.json());
  }

  /**
   * Bounded, read-only listing of a subcollection (`matches/{id}/roundArchive`).
   * `pageSize` is capped by the caller so an oversized archive collection is
   * detectable as an overflow instead of being silently truncated. The path
   * goes through `assertPath`: no caller-supplied value can escape the
   * document namespace or inject a query parameter.
   */
  async function listCollection(path, limit = 100) {
    assertPath(path);
    if (!Number.isInteger(limit) || limit < 1 || limit > 500) {
      throw new Error("firestoreRest: invalid collection limit.");
    }
    const response = await request(
      "GET",
      `${documentUrl(path)}?pageSize=${limit}`,
    );
    if (!response.ok) {
      throw new Error(`firestoreRest: list failed (${response.status}).`);
    }
    const body = await response.json();
    if (!body || !Array.isArray(body.documents)) {
      throw new Error("firestoreRest: list returned an unreadable page.");
    }
    return body.documents
      .filter((doc) => doc && typeof doc.name === "string")
      .map((doc) => ({ name: doc.name, fields: doc.fields ?? {} }));
  }

  /**
   * Field-level PATCH restricted to the ranked-progression contract. `updateMask`
   * and `fields` must name the same fields; a stray client field is refused
   * before any request is made.
   */
  async function patchFields(path, fields, updateMask) {
    const url = documentUrl(path);
    if (
      !fields ||
      typeof fields !== "object" ||
      Array.isArray(fields) ||
      !Array.isArray(updateMask) ||
      updateMask.length === 0
    ) {
      throw new Error("firestoreRest: patch fields and mask are required.");
    }
    const mask = [...updateMask];
    if (new Set(mask).size !== mask.length) {
      throw new Error("firestoreRest: duplicate field in updateMask.");
    }
    for (const field of mask) {
      if (!FOLDED_FIELD_SET.has(field)) {
        throw new Error("firestoreRest: updateMask contains a non-folded field.");
      }
    }
    const names = Object.keys(fields);
    if (
      names.length !== mask.length ||
      names.some((name) => !FOLDED_FIELD_SET.has(name) || !mask.includes(name))
    ) {
      throw new Error("firestoreRest: fields must match updateMask exactly.");
    }
    const patchFieldsValue = {};
    for (const name of names) patchFieldsValue[name] = toFirestoreValue(fields[name]);
    const query = mask
      .map((name) => `updateMask.fieldPaths=${encodeURIComponent(name)}`)
      .join("&");
    const response = await request("PATCH", `${url}?${query}`, {
      fields: patchFieldsValue,
    });
    if (!response.ok) {
      throw new Error(`firestoreRest: patch failed (${response.status}).`);
    }
    return response.json();
  }

  return Object.freeze({
    readDoc,
    listCollection,
    queryMatchesCreatedAfter,
    queryCompletedMatchesCreatedAfter,
    patchFields,
  });
}
