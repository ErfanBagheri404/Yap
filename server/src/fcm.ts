// Optional FCM HTTP v1 sender. Configured only when FCM_PROJECT + FCM_SA (service-account
// JSON) are set; otherwise every call is a no-op and push is skipped silently.

interface Env {
  FCM_PROJECT?: string;
  FCM_SA?: string;
}

export interface FcmStorage {
  get(key: string): Promise<unknown>;
  put(key: string, value: unknown): Promise<void>;
}

const TOKEN_KEY = "fcm_access_token";

interface CachedToken {
  token: string;
  exp: number; // unix ms
}

function pemToDer(pem: string): Uint8Array {
  const b64 = pem.replace(/-----[^-]+-----/g, "").replace(/\s+/g, "");
  const bin = atob(b64);
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
}

function b64urlBytes(bytes: Uint8Array): string {
  let s = "";
  for (const b of bytes) s += String.fromCharCode(b);
  return btoa(s).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

async function signServiceJwt(sa: any, scope: string): Promise<string> {
  const now = Math.floor(Date.now() / 1000);
  const head = b64urlBytes(new TextEncoder().encode(JSON.stringify({ alg: "RS256", typ: "JWT", kid: sa.private_key_id })));
  const body = b64urlBytes(
    new TextEncoder().encode(
      JSON.stringify({ iss: sa.client_email, scope, aud: "https://oauth2.googleapis.com/token", iat: now, exp: now + 3600 }),
    ),
  );
  const key = await crypto.subtle.importKey(
    "pkcs8",
    pemToDer(sa.private_key),
    { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
    false,
    ["sign"],
  );
  const sig = await crypto.subtle.sign("RSASSA-PKCS1-v1_5", key, new TextEncoder().encode(`${head}.${body}`));
  return `${head}.${body}.${b64urlBytes(new Uint8Array(sig))}`;
}

export async function configured(env: Env): Promise<boolean> {
  return Boolean(env.FCM_PROJECT && env.FCM_SA);
}

async function accessToken(env: Env, storage: FcmStorage): Promise<string | null> {
  const cached = (await storage.get(TOKEN_KEY)) as CachedToken | null;
  if (cached && cached.exp - 60_000 > Date.now()) return cached.token;
  let sa: any;
  try {
    sa = JSON.parse(env.FCM_SA!);
  } catch {
    return null;
  }
  const assertion = await signServiceJwt(sa, "https://www.googleapis.com/auth/firebase.messaging");
  const res = await fetch("https://oauth2.googleapis.com/token", {
    method: "POST",
    headers: { "content-type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
      assertion,
    }),
  });
  if (!res.ok) return null;
  const data: any = await res.json();
  const token = String(data.access_token ?? "");
  if (!token) return null;
  const exp = Date.now() + (Number(data.expires_in ?? 3500) * 1000);
  await storage.put(TOKEN_KEY, { token, exp } satisfies CachedToken);
  return token;
}

/** Returns "unregistered" when the device token is dead (caller should prune it), else null. */
export async function sendPush(
  env: Env,
  storage: FcmStorage,
  deviceToken: string,
  payload: { data: Record<string, string>; notification: { title: string; body: string } },
): Promise<"ok" | "unregistered" | null> {
  if (!(await configured(env))) return null;
  const access = await accessToken(env, storage);
  if (!access) return null;
  const res = await fetch(`https://fcm.googleapis.com/v1/projects/${env.FCM_PROJECT}/messages:send`, {
    method: "POST",
    headers: { authorization: `Bearer ${access}`, "content-type": "application/json" },
    body: JSON.stringify({ message: { token: deviceToken, ...payload } }),
  });
  if (res.ok) return "ok";
  if (res.status === 404 || res.status === 400) {
    const text = await res.text().catch(() => "");
    if (text.includes("UNREGISTERED") || text.includes("NOT_FOUND")) return "unregistered";
  }
  return null;
}
