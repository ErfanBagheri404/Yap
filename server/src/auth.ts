// WebCrypto-only auth primitives: PBKDF2-SHA256 password hashing + HS256 JWT.

const enc = new TextEncoder();

export function b64url(bytes: Uint8Array): string {
  let s = "";
  for (const b of bytes) s += String.fromCharCode(b);
  return btoa(s).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

export function b64urlJson(value: unknown): string {
  return b64url(enc.encode(JSON.stringify(value)));
}

export function fromB64url(s: string): Uint8Array {
  const t = s.replace(/-/g, "+").replace(/_/g, "/");
  const padded = t.padEnd(Math.ceil(t.length / 4) * 4, "=");
  const bin = atob(padded);
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
}

export function newId(prefix: string): string {
  const b = crypto.getRandomValues(new Uint8Array(6));
  let hex = "";
  for (const x of b) hex += x.toString(16).padStart(2, "0");
  return prefix + hex;
}

// Dev fallback only: in production set JWT_SECRET via `wrangler secret put JWT_SECRET`.
export function jwtSecret(env: { JWT_SECRET?: string }): string {
  return env.JWT_SECRET ?? "dev-secret-do-not-deploy";
}

async function hmacKey(secret: string, usage: KeyUsage): Promise<CryptoKey> {
  return crypto.subtle.importKey("raw", enc.encode(secret), { name: "HMAC", hash: "SHA-256" }, false, [usage]);
}

export interface JwtPayload {
  sub: string;
  exp: number;
}

export async function signJwt(payload: JwtPayload, secret: string): Promise<string> {
  const head = b64urlJson({ alg: "HS256", typ: "JWT" });
  const body = b64urlJson(payload);
  const key = await hmacKey(secret, "sign");
  const sig = await crypto.subtle.sign("HMAC", key, enc.encode(`${head}.${body}`));
  return `${head}.${body}.${b64url(new Uint8Array(sig))}`;
}

export async function verifyJwt(token: string, secret: string): Promise<JwtPayload | null> {
  const parts = (token ?? "").split(".");
  if (parts.length !== 3) return null;
  try {
    const key = await hmacKey(secret, "verify");
    const ok = await crypto.subtle.verify(
      "HMAC",
      key,
      fromB64url(parts[2]),
      enc.encode(`${parts[0]}.${parts[1]}`),
    );
    if (!ok) return null;
    const payload = JSON.parse(new TextDecoder().decode(fromB64url(parts[1])));
    if (typeof payload.sub !== "string" || typeof payload.exp !== "number") return null;
    if (payload.exp * 1000 < Date.now()) return null;
    return payload as JwtPayload;
  } catch {
    return null;
  }
}

// Cloudflare Workers WebCrypto rejects PBKDF2 iteration counts above 100k.
const PBKDF2_ITERS = 100_000;

async function pbkdf2(password: string, salt: Uint8Array, iterations: number): Promise<Uint8Array> {
  const base = await crypto.subtle.importKey("raw", enc.encode(password), "PBKDF2", false, ["deriveBits"]);
  const bits = await crypto.subtle.deriveBits(
    { name: "PBKDF2", hash: "SHA-256", salt, iterations },
    base,
    256,
  );
  return new Uint8Array(bits);
}

export interface PasswordRecord {
  hash: string;
  salt: string;
  iters: number;
}

export async function hashPassword(password: string): Promise<PasswordRecord> {
  const salt = crypto.getRandomValues(new Uint8Array(16));
  const hash = await pbkdf2(password, salt, PBKDF2_ITERS);
  return { hash: b64url(hash), salt: b64url(salt), iters: PBKDF2_ITERS };
}

function timingSafeEqual(a: Uint8Array, b: Uint8Array): boolean {
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) diff |= a[i] ^ b[i];
  return diff === 0;
}

export async function verifyPassword(
  password: string,
  record: { hash: string; salt: string; iters: number },
): Promise<boolean> {
  const calc = await pbkdf2(password, fromB64url(record.salt), record.iters);
  return timingSafeEqual(calc, fromB64url(record.hash));
}

export function json(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "content-type": "application/json; charset=utf-8" },
  });
}
