// Yap server e2e test. Requires `wrangler dev --local --port 8787` running.
// Prints one `PASS <name>` per assertion, `FAIL <name>: <detail>` on failure, exits non-zero on any failure.
const BASE = process.env.BASE_URL ?? "http://localhost:8787";
const WS_BASE = BASE.replace(/^http/, "ws");
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

let failures = 0;
const pass = (name) => console.log(`PASS ${name}`);
const fail = (name, detail) => {
  failures++;
  console.log(`FAIL ${name}: ${detail}`);
};
const check = (name, cond, detail = "") => (cond ? pass(name) : fail(name, detail));

async function api(method, path, { token, body } = {}) {
  const res = await fetch(BASE + path, {
    method,
    headers: {
      "content-type": "application/json",
      ...(token ? { authorization: `Bearer ${token}` } : {}),
    },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  let data = null;
  try {
    data = await res.json();
  } catch {
    /* non-JSON */
  }
  return { status: res.status, data };
}

function connect(token) {
  return new Promise((resolve, reject) => {
    const ws = new WebSocket(`${WS_BASE}/api/ws?token=${encodeURIComponent(token)}`);
    const frames = [];
    const timers = [];
    ws.onmessage = (ev) => frames.push(JSON.parse(ev.data));
    ws.addEventListener("close", (ev) => timers.push({ code: ev.code }));
    ws.onopen = () => resolve({ ws, frames, closed: timers });
    ws.onerror = () => reject(new Error("websocket error"));
    setTimeout(() => reject(new Error("websocket connect timeout")), 5000);
  });
}

async function waitFor(frames, pred, timeoutMs = 3000) {
  const start = Date.now();
  while (Date.now() - start < timeoutMs) {
    const hit = frames.find(pred);
    if (hit) return hit;
    await sleep(40);
  }
  return null;
}

function closeWs(ws) {
  return new Promise((resolve) => {
    if (ws.readyState === WebSocket.CLOSED) return resolve();
    ws.onclose = () => resolve();
    ws.close();
    setTimeout(resolve, 2000);
  });
}

const rnd = Math.random().toString(36).slice(2, 8);
const ALICE = `alice_${rnd}`.slice(0, 20);
const BOB = `bob_${rnd}`.slice(0, 20);
const PASS = "hunter2secret";

try {
  // --- auth ---
  const regA = await api("POST", "/api/register", { body: { username: ALICE, password: PASS, displayName: "Alice" } });
  check("register alice", regA.status === 201 && regA.data?.user?.username === ALICE && typeof regA.data?.token === "string", JSON.stringify(regA));
  const aliceToken = regA.data?.token;

  const regB = await api("POST", "/api/register", { body: { username: BOB, password: PASS, displayName: "Bob" } });
  check("register bob", regB.status === 201 && regB.data?.user?.username === BOB, JSON.stringify(regB));
  const bobToken = regB.data?.token;

  const dup = await api("POST", "/api/register", { body: { username: ALICE, password: PASS, displayName: "A" } });
  check("duplicate username 409", dup.status === 409, `status=${dup.status}`);

  const badLogin = await api("POST", "/api/login", { body: { username: ALICE, password: "wrong-password" } });
  check("wrong password 401", badLogin.status === 401, `status=${badLogin.status}`);

  const login = await api("POST", "/api/login", { body: { username: ALICE, password: PASS } });
  check("login alice", login.status === 200 && typeof login.data?.token === "string", JSON.stringify(login));

  const me = await api("GET", "/api/me", { token: aliceToken });
  check("GET /api/me", me.status === 200 && me.data?.user?.username === ALICE, JSON.stringify(me));

  // --- dm idempotency ---
  const dm1 = await api("POST", "/api/chats", { token: aliceToken, body: { type: "dm", username: BOB } });
  check("create dm", dm1.status === 201 && /^c_[0-9a-f]{12}$/.test(dm1.data?.chat?.id ?? ""), JSON.stringify(dm1));
  const chatId = dm1.data?.chat?.id;
  const dm2 = await api("POST", "/api/chats", { token: aliceToken, body: { type: "dm", username: BOB } });
  check("dm idempotent same chat id", dm2.status < 300 && dm2.data?.chat?.id === chatId, JSON.stringify(dm2));

  // --- websockets ---
  const bobConn = await connect(bobToken);
  const helloBob = await waitFor(bobConn.frames, (f) => f.t === "hello");
  check("bob ws hello", helloBob?.user?.username === BOB, JSON.stringify(helloBob));

  const aliceConn = await connect(aliceToken);
  const helloAlice = await waitFor(aliceConn.frames, (f) => f.t === "hello");
  check("alice ws hello", helloAlice?.user?.username === ALICE, JSON.stringify(helloAlice));
  const aliceId = helloAlice?.user?.id;

  const presence = await waitFor(bobConn.frames, (f) => f.t === "presence" && f.user === aliceId && f.online === true);
  check("presence online on connect", Boolean(presence), JSON.stringify(bobConn.frames));

  // --- send / ack / msg ---
  const cid = crypto.randomUUID();
  aliceConn.ws.send(JSON.stringify({ t: "send", cid, chat: chatId, text: "hello from alice", replyTo: null }));
  const ack = await waitFor(aliceConn.frames, (f) => f.t === "ack" && f.cid === cid);
  check("alice gets ack", ack && ack.chat === chatId && ack.seq === 1 && /^m_[0-9a-f]{12}$/.test(ack.id ?? ""), JSON.stringify(ack));
  const msg = await waitFor(bobConn.frames, (f) => f.t === "msg" && f.cid === undefined && f.seq === 1);
  check("bob gets msg", msg && msg.text === "hello from alice" && msg.from === aliceId && msg.chat === chatId, JSON.stringify(msg));
  await sleep(300);
  check("sender not echoed msg", aliceConn.frames.filter((f) => f.t === "msg").length === 0, JSON.stringify(aliceConn.frames));

  // --- unread in chat list ---
  const chatsBob = await api("GET", "/api/chats", { token: bobToken });
  const bobChat = chatsBob.data?.chats?.find((c) => c.id === chatId);
  check("bob chat unread=1", chatsBob.status === 200 && bobChat?.unread === 1 && bobChat?.lastSeq === 1, JSON.stringify(bobChat));

  // --- typing (server-throttled) ---
  aliceConn.ws.send(JSON.stringify({ t: "typing", chat: chatId, on: true }));
  const typing = await waitFor(bobConn.frames, (f) => f.t === "typing" && f.user === aliceId && f.on === true);
  check("typing relayed alice->bob", Boolean(typing), JSON.stringify(bobConn.frames));

  // --- read cursor relayed ---
  aliceConn.ws.send(JSON.stringify({ t: "read", chat: chatId, upTo: 1 }));
  const read = await waitFor(bobConn.frames, (f) => f.t === "read" && f.user === aliceId && f.upTo === 1);
  check("read relayed alice->bob", Boolean(read), JSON.stringify(bobConn.frames));

  // --- reconnect + idempotent resend ---
  await closeWs(aliceConn.ws);
  await sleep(200);
  const alice2 = await connect(aliceToken);
  const hello2 = await waitFor(alice2.frames, (f) => f.t === "hello");
  check("alice reconnect hello", Boolean(hello2), JSON.stringify(alice2.frames));
  alice2.ws.send(JSON.stringify({ t: "send", cid, chat: chatId, text: "hello from alice", replyTo: null }));
  const ack2 = await waitFor(alice2.frames, (f) => f.t === "ack" && f.cid === cid);
  check("resend same cid same seq", ack2 && ack2.seq === ack?.seq && ack2.id === ack?.id, `ack2=${JSON.stringify(ack2)} ack=${JSON.stringify(ack)}`);
  await sleep(1200);
  const dupMsgs = bobConn.frames.filter((f) => f.t === "msg" && f.seq > 1);
  check("no duplicate msg after resend", dupMsgs.length === 0, JSON.stringify(dupMsgs));

  // --- history ---
  const hist = await api("GET", `/api/chats/${chatId}/messages?after=0&limit=50`, { token: aliceToken });
  check("history after=0", hist.status === 200 && hist.data?.messages?.length === 1 && hist.data?.messages?.[0]?.seq === 1 && hist.data?.hasMore === false, JSON.stringify(hist));
  const hist2 = await api("GET", `/api/chats/${chatId}/messages?after=1&limit=50`, { token: aliceToken });
  check("history after=seq", hist2.status === 200 && hist2.data?.messages?.length === 0, JSON.stringify(hist2));

  // --- presence / users / devices ---
  const userBob = await api("GET", `/api/users/${BOB}`, { token: aliceToken });
  check("GET /api/users/:username online", userBob.status === 200 && userBob.data?.user?.username === BOB && userBob.data?.online === true, JSON.stringify(userBob));

  const devAdd = await api("POST", "/api/devices", { token: aliceToken, body: { fcmToken: `tok-${rnd}`, platform: "android" } });
  const devDel = await api("DELETE", "/api/devices", { token: aliceToken, body: { fcmToken: `tok-${rnd}` } });
  check("devices add+delete", devAdd.status === 201 && devDel.status === 200, `${devAdd.status}/${devDel.status}`);

  // --- bad token close code ---
  const bad = await connect("not.a.jwt");
  await closeWs(bad.ws);
  await sleep(300);
  check("bad token closed", bad.closed.some((c) => c.code === 4001), JSON.stringify(bad.closed));

  await closeWs(alice2.ws);
  await closeWs(bobConn.ws);
} catch (err) {
  fail("unexpected error", err?.stack ?? String(err));
}

if (failures > 0) {
  console.log(`\n${failures} assertion(s) failed`);
  process.exit(1);
}
console.log("\nALL PASS");
