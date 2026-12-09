// Yap server entrypoint: REST router + WebSocket upgrade → user's InboxDO.
import { IndexDO } from "./index-do";
import { RoomDO } from "./room-do";
import { InboxDO } from "./inbox-do";
import { verifyJwt, jwtSecret, json } from "./auth";

export { IndexDO, RoomDO, InboxDO };

interface Env {
  JWT_SECRET?: string;
  INDEX: DurableObjectNamespace;
  ROOM: DurableObjectNamespace;
  INBOX: DurableObjectNamespace;
}

async function authenticate(request: Request, env: Env): Promise<string | null> {
  const header = request.headers.get("Authorization") ?? "";
  const token = header.startsWith("Bearer ") ? header.slice(7) : "";
  if (!token) return null;
  const payload = await verifyJwt(token, jwtSecret(env));
  return payload ? payload.sub : null;
}

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    const url = new URL(request.url);

    if (url.pathname === "/api/ws") {
      const token = url.searchParams.get("token") ?? "";
      const payload = await verifyJwt(token, jwtSecret(env));
      const headers = new Headers(request.headers);
      let target: DurableObjectStub;
      if (payload) {
        headers.set("x-yap-user", payload.sub);
        target = env.INBOX.get(env.INBOX.idFromName(payload.sub));
      } else {
        // Route to a shared throwaway instance so it can accept and close 4001.
        headers.set("x-yap-bad-token", "1");
        target = env.INBOX.get(env.INBOX.idFromName("__badtoken__"));
      }
      return target.fetch(new Request(url.toString(), { method: "GET", headers }));
    }

    if (!url.pathname.startsWith("/api/")) return json({ error: "not_found" }, 404);

    const open = url.pathname === "/api/register" || url.pathname === "/api/login";
    let userId: string | null = null;
    if (!open) {
      userId = await authenticate(request, env);
      if (!userId) return json({ error: "unauthorized" }, 401);
    }

    const headers = new Headers(request.headers);
    if (userId) headers.set("x-yap-user", userId);
    const forwarded = new Request(request, { headers });
    const res = await env.INDEX.get(env.INDEX.idFromName("index")).fetch(forwarded);

    // /api/users/:username → {user, online}; online comes from the user's InboxDO.
    if (res.ok && /^\/api\/users\/[^/]+$/.test(url.pathname)) {
      const data: any = await res.json().catch(() => null);
      if (data?.user?.id) {
        let online = false;
        try {
          online = await env.INBOX.get(env.INBOX.idFromName(data.user.id)).isOnline();
        } catch {
          online = false;
        }
        return json({ user: data.user, online });
      }
    }
    return res;
  },
};
