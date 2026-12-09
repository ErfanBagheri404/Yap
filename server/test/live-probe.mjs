// Live app probe: register a peer, open DM with `erfan`, send a message, wait for UI reply.
const BASE = "http://127.0.0.1:8788";
const WS = BASE.replace(/^http/, "ws");
const rnd = Math.random().toString(36).slice(2, 7);
const name = `probe_${rnd}`;
const pass = "hunter2secret";
const api = async (method, path, token, body) => {
  const res = await fetch(BASE + path, {
    method,
    headers: { "content-type": "application/json", ...(token ? { authorization: `Bearer ${token}` } : {}) },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  return { status: res.status, data: await res.json().catch(() => null) };
};
const reg = await api("POST", "/api/register", null, { username: name, password: pass, displayName: `Probe ${rnd}` });
if (reg.status !== 201) throw new Error("register failed " + JSON.stringify(reg));
const token = reg.data.token;
const dm = await api("POST", "/api/chats", token, { type: "dm", username: "erfan" });
if (dm.status >= 300) throw new Error("dm failed " + JSON.stringify(dm));
const chat = dm.data.chat.id;
console.log(`PEER ${name} CHAT ${chat}`);
const ws = new WebSocket(`${WS}/api/ws?token=${encodeURIComponent(token)}`);
await new Promise((resolve, reject) => { ws.onopen = resolve; ws.onerror = reject; });
ws.send(JSON.stringify({ t: "send", cid: crypto.randomUUID(), chat, text: `live probe ${rnd}`, replyTo: null }));
let acked = false;
ws.onmessage = (e) => {
  const f = JSON.parse(e.data);
  if (f.t === "ack" && !acked) { acked = true; console.log("ACK", f.seq); }
  if (f.t === "msg") {
    console.log(`REPLY ${JSON.stringify(f.text)}`);
    ws.close();
    process.exit(f.text.includes(rnd) ? 0 : 2);
  }
};
setTimeout(() => { console.log("TIMEOUT no reply"); process.exit(1); }, 120_000);
