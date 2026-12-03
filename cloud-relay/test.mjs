#!/usr/bin/env node
/**
 * Local protocol + persistence tests against wrangler dev (no Cloudflare account required).
 */
import { spawn } from "node:child_process";
import { once } from "node:events";
import net from "node:net";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { WebSocket } from "ws";

const root = path.dirname(fileURLToPath(import.meta.url));
const IDLE_TTL_MS = 2500;
let PORT = Number.parseInt(process.env.TWININK_TEST_PORT || "0", 10);
let BASE = "";
let WS_BASE = "";

function setPort(port) {
  PORT = port;
  BASE = `http://127.0.0.1:${PORT}`;
  WS_BASE = `ws://127.0.0.1:${PORT}`;
}

function randCode() {
  const alphabet = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
  let s = "";
  for (let i = 0; i < 6; i++) s += alphabet[Math.floor(Math.random() * alphabet.length)];
  return s;
}

function freePort() {
  return new Promise((resolve, reject) => {
    const server = net.createServer();
    server.listen(0, "127.0.0.1", () => {
      const addr = server.address();
      const port = typeof addr === "object" && addr ? addr.port : 0;
      server.close((err) => (err ? reject(err) : resolve(port)));
    });
    server.on("error", reject);
  });
}

async function openClient(url, retries = 8) {
  const ws = await new Promise((resolve, reject) => {
    const tryOpen = (left) => {
      const socket = new WebSocket(url);
      socket.on("error", () => {});
      const fail = (err) => {
        try { socket.terminate(); } catch {}
        if (left <= 0) reject(err);
        else setTimeout(() => tryOpen(left - 1), 300);
      };
      socket.once("open", () => resolve(socket));
      socket.once("unexpected-response", (_req, res) => {
        let body = "";
        res.on("data", (c) => { body += c; });
        res.on("end", () => {
          fail(new Error(`Unexpected server response: ${res.statusCode} ${body} url=${url}`));
        });
      });
      socket.once("error", (err) => fail(err));
    };
    tryOpen(retries);
  });
  const inbox = [];
  const waiters = [];
  ws.on("message", (data) => {
    const msg = JSON.parse(data.toString());
    if (waiters.length) waiters.shift()(msg);
    else inbox.push(msg);
  });
  const next = (timeoutMs = 4000) =>
    new Promise((resolve, reject) => {
      if (inbox.length) return resolve(inbox.shift());
      const timer = setTimeout(() => reject(new Error("Timed out waiting for message")), timeoutMs);
      waiters.push((msg) => {
        clearTimeout(timer);
        resolve(msg);
      });
    });
  const send = (obj) =>
    ws.send(
      JSON.stringify({
        v: 1,
        msgId: obj.msgId || crypto.randomUUID(),
        ts: Date.now(),
        ...obj,
      }),
    );
  const close = () =>
    new Promise((resolve) => {
      if (ws.readyState === WebSocket.CLOSED) return resolve();
      ws.once("close", () => resolve());
      ws.close();
    });
  return { ws, next, send, close, drain: () => inbox.splice(0, inbox.length) };
}

async function expectType(client, type) {
  const msg = await client.next();
  if (msg.type !== type) {
    throw new Error(`Expected ${type}, got ${msg.type} ${JSON.stringify(msg)}`);
  }
  return msg;
}

async function startWrangler() {
  if (!PORT) setPort(await freePort());
  else setPort(PORT);
  const bin = path.join(root, "node_modules/.bin/wrangler");
  const persistTo = path.join(root, ".wrangler", `test-run-${process.pid}-${PORT}`);
  const child = spawn(
    bin,
    [
      "dev",
      "--local",
      "--ip", "127.0.0.1",
      "--port", String(PORT),
      "--var", "TEST_HOOKS:1",
      "--show-interactive-dev-session", "false",
      "--persist-to", persistTo,
    ],
    {
      cwd: root,
      env: { ...process.env, WRANGLER_SEND_METRICS: "false", CI: "1" },
      stdio: ["ignore", "pipe", "pipe"],
    },
  );
  let output = "";
  const ready = new Promise((resolve, reject) => {
    const timer = setTimeout(() => {
      reject(new Error(`wrangler dev did not become ready on ${BASE}.\n${output}`));
    }, 60_000);
    const onData = (buf) => {
      output += buf.toString();
    };
    child.stdout.on("data", onData);
    child.stderr.on("data", onData);
    const onExit = (code) => {
      clearTimeout(timer);
      reject(new Error(`wrangler dev exited ${code}\n${output}`));
    };
    child.on("exit", onExit);
    const poll = async () => {
      const deadline = Date.now() + 55_000;
      while (Date.now() < deadline) {
        try {
          const res = await fetch(`${BASE}/health`);
          if (res.ok) {
            const body = await res.json();
            if (body && body.ok && body.service === "twinink-relay") {
              clearTimeout(timer);
              child.off("exit", onExit);
              resolve();
              return;
            }
          }
        } catch {
          // not up yet
        }
        await new Promise((r) => setTimeout(r, 200));
      }
      clearTimeout(timer);
      reject(new Error(`health check never succeeded on ${BASE}.\n${output}`));
    };
    void poll().catch((err) => {
      clearTimeout(timer);
      reject(err);
    });
  });
  console.log(`starting wrangler dev on ${BASE}`);
  await ready;
  child.output = output;
  console.log("wrangler dev is ready");
  return child;
}

async function protocolTests() {
  const code = randCode();
  const base = `${WS_BASE}/room/${code}`;

  const a = await openClient(base);
  a.send({ type: "hello", authorId: "author-a", roomCode: code });
  const welcomeA = await expectType(a, "welcome");
  if (welcomeA.peerCount !== 1) throw new Error("A should be alone after join");

  const b = await openClient(`${base}?ignored=1`);
  b.send({ type: "hello", authorId: "author-b", roomCode: code.toLowerCase() });
  const welcomeB = await expectType(b, "welcome");
  if (welcomeB.peerCount !== 2) throw new Error("B should see two peers");
  const joinOnA = await expectType(a, "peer_join");
  if (joinOnA.authorId !== "author-b") throw new Error("A should be notified of B");

  const stroke = {
    strokeId: "stroke-1",
    authorId: "author-a",
    color: "#FFE85D4C",
    width: 0.012,
    tool: "pen",
    startedAt: Date.now(),
    endedAt: null,
    points: [{ x: 0.1, y: 0.2, p: 1, t: 0 }],
  };
  a.send({ type: "stroke_begin", stroke });
  await expectType(a, "ack");
  const beginOnB = await expectType(b, "stroke_begin");
  if (beginOnB.stroke.strokeId !== "stroke-1") throw new Error("B did not receive stroke_begin");

  a.send({
    type: "stroke_points",
    strokeId: "stroke-1",
    authorId: "author-a",
    points: [
      { x: 0.15, y: 0.25, t: 16 },
      { x: 0.2, y: 0.3, t: 32 },
    ],
  });
  await expectType(a, "ack");
  const ptsOnB = await expectType(b, "stroke_points");
  if (ptsOnB.points.length !== 2) throw new Error("B should receive two incremental points");

  a.send({ type: "stroke_end", strokeId: "stroke-1", authorId: "author-a", endedAt: Date.now() });
  await expectType(a, "ack");
  await expectType(b, "stroke_end");

  a.send({ type: "undo", authorId: "author-a" });
  await expectType(a, "ack");
  const undoOnB = await expectType(b, "undo");
  if (undoOnB.strokeId !== "stroke-1") throw new Error("Undo should name stroke-1");

  a.send({ type: "redo", authorId: "author-a" });
  await expectType(a, "ack");
  const redoOnB = await expectType(b, "redo");
  if (!redoOnB.stroke || redoOnB.stroke.points.length !== 3) {
    throw new Error("Redo should return the full stroke with all points");
  }

  await b.close();
  const leaveOnA = await expectType(a, "peer_leave");
  if (leaveOnA.peerCount !== 1) throw new Error("A should be alone after B leaves");

  const c = await openClient(base);
  c.send({ type: "hello", authorId: "author-c", roomCode: code });
  const welcomeC = await expectType(c, "welcome");
  if (welcomeC.snapshot.strokes.length !== 1) throw new Error("Late joiner should get the visible stroke");
  if (welcomeC.snapshot.strokes[0].points.length !== 3) throw new Error("Snapshot points incomplete");
  await expectType(a, "peer_join");

  const d = await openClient(base);
  d.send({ type: "hello", authorId: "author-d", roomCode: code });
  const full = await expectType(d, "error");
  if (full.code !== "room_full") throw new Error(`Expected room_full, got ${full.code}`);

  const c2 = await openClient(base);
  c2.send({ type: "hello", authorId: "author-c", roomCode: code });
  const welcomeC2 = await expectType(c2, "welcome");
  if (welcomeC2.peerCount !== 2) throw new Error("Reconnect should not count as a third peer");
  if (welcomeC2.snapshot.strokes[0].strokeId !== "stroke-1") throw new Error("Reconnect snapshot missing stroke");

  await a.close();
  await c.close();
  await c2.close();
  await d.close();
}

async function persistenceTest() {
  const code = randCode();
  const base = `${WS_BASE}/room/${code}`;
  const a = await openClient(base);
  a.send({ type: "hello", authorId: "persist-a", roomCode: code });
  await expectType(a, "welcome");
  a.send({
    type: "stroke_begin",
    stroke: {
      strokeId: "persist-stroke",
      authorId: "persist-a",
      color: "#FF2A9D8F",
      width: 0.01,
      tool: "pen",
      startedAt: Date.now(),
      points: [{ x: 0.4, y: 0.5, t: 0 }],
    },
  });
  await expectType(a, "ack");
  a.send({ type: "stroke_end", strokeId: "persist-stroke", authorId: "persist-a", endedAt: Date.now() });
  await expectType(a, "ack");
  await a.close();

  const b = await openClient(base);
  b.send({ type: "hello", authorId: "persist-b", roomCode: code });
  const welcome = await expectType(b, "welcome");
  if (welcome.snapshot.strokes.length !== 1 || welcome.snapshot.strokes[0].strokeId !== "persist-stroke") {
    throw new Error("Persisted snapshot missing after all peers disconnected");
  }
  await b.close();
}

async function expiryTest() {
  const code = randCode();
  const base = `${WS_BASE}/room/${code}`;
  const a = await openClient(base);
  a.send({ type: "hello", authorId: "expire-a", roomCode: code });
  await expectType(a, "welcome");
  a.send({
    type: "stroke_begin",
    stroke: {
      strokeId: "expire-stroke",
      authorId: "expire-a",
      color: "#FFE85D4C",
      width: 0.01,
      tool: "pen",
      startedAt: Date.now(),
      points: [{ x: 0.2, y: 0.3, t: 0 }],
    },
  });
  await expectType(a, "ack");
  await a.close();

  const expire = await fetch(`${BASE}/__test/expire/${code}`, { method: "POST" });
  if (!expire.ok) {
    throw new Error(`expire hook failed: ${expire.status} ${await expire.text()}`);
  }

  const b = await openClient(base);
  b.send({ type: "hello", authorId: "expire-b", roomCode: code });
  const welcome = await expectType(b, "welcome");
  if (welcome.snapshot.strokes.length !== 0) {
    throw new Error("Empty room should expire after the idle TTL");
  }
  await b.close();
}

async function healthTest() {
  const health = await fetch(`${BASE}/health`).then((r) => r.json());
  if (!health.ok || health.service !== "twinink-relay") throw new Error("Health check failed");
  const missing = await fetch(`${BASE}/nope`);
  if (missing.status !== 400) throw new Error(`Expected 400 for missing code, got ${missing.status}`);
}

async function main() {
  const child = await startWrangler();
  try {
    await healthTest();
    await protocolTests();
    await persistenceTest();
    await expiryTest();
    console.log("cloud-relay tests passed");
  } catch (err) {
    console.error("--- wrangler output ---");
    console.error(child.output || "(not captured on child)");
    throw err;
  } finally {
    child.kill("SIGTERM");
    await Promise.race([
      once(child, "exit"),
      new Promise((r) => setTimeout(r, 2000)),
    ]);
    if (!child.killed) child.kill("SIGKILL");
  }
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
