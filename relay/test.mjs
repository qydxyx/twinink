#!/usr/bin/env node
/**
 * Protocol-level test of the Twinink relay: two peers sync strokes,
 * undo/redo/clear, reconnect gets a snapshot, a third peer is rejected.
 */
import { once } from "node:events";
import { createServer } from "node:http";
import { WebSocket } from "ws";
import { createRelayServer } from "./server.mjs";

function listenRandom(server) {
  return new Promise((resolve, reject) => {
    server.listen(0, "127.0.0.1", () => resolve(server.address().port));
    server.on("error", reject);
  });
}

function openClient(url) {
  const ws = new WebSocket(url);
  const inbox = [];
  const waiters = [];
  ws.on("message", (data) => {
    const msg = JSON.parse(data.toString());
    if (waiters.length) waiters.shift()(msg);
    else inbox.push(msg);
  });
  const next = (timeoutMs = 3000) =>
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

async function main() {
  const { server, close } = createRelayServer();
  const port = await listenRandom(server);
  const code = "A7K3MQ";
  const base = `ws://127.0.0.1:${port}/room/${code}`;

  const a = openClient(base);
  await once(a.ws, "open");
  a.send({ type: "hello", authorId: "author-a", roomCode: code });
  const welcomeA = await expectType(a, "welcome");
  if (welcomeA.peerCount !== 1) throw new Error("A should be alone after join");
  if (welcomeA.snapshot.strokes.length !== 0) throw new Error("Fresh room should be empty");

  const b = openClient(`${base}?ignored=1`);
  await once(b.ws, "open");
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

  // Late joiner: B leaves, C joins and must receive the snapshot.
  await b.close();
  const leaveOnA = await expectType(a, "peer_leave");
  if (leaveOnA.peerCount !== 1) throw new Error("A should be alone after B leaves");

  const c = openClient(base);
  await once(c.ws, "open");
  c.send({ type: "hello", authorId: "author-c", roomCode: code });
  const welcomeC = await expectType(c, "welcome");
  if (welcomeC.snapshot.strokes.length !== 1) throw new Error("Late joiner should get the visible stroke");
  if (welcomeC.snapshot.strokes[0].points.length !== 3) throw new Error("Snapshot points incomplete");
  await expectType(a, "peer_join");

  // Third distinct peer while two are present must be rejected.
  const d = openClient(base);
  await once(d.ws, "open");
  d.send({ type: "hello", authorId: "author-d", roomCode: code });
  const full = await expectType(d, "error");
  if (full.code !== "room_full") throw new Error(`Expected room_full, got ${full.code}`);

  // Reconnect with the same authorId is allowed (replaces the old socket).
  const c2 = openClient(base);
  await once(c2.ws, "open");
  c2.send({ type: "hello", authorId: "author-c", roomCode: code });
  const welcomeC2 = await expectType(c2, "welcome");
  if (welcomeC2.peerCount !== 2) throw new Error("Reconnect should not count as a third peer");
  if (welcomeC2.snapshot.strokes[0].strokeId !== "stroke-1") throw new Error("Reconnect snapshot missing stroke");

  a.send({ type: "clear", authorId: "author-a" });
  await expectType(a, "ack");
  await expectType(c2, "clear");
  a.send({ type: "resync", authorId: "author-a" });
  const snap = await expectType(a, "snapshot");
  if (snap.snapshot.strokes.length !== 0) throw new Error("Clear should empty the snapshot");

  // Health endpoint
  const health = await fetch(`http://127.0.0.1:${port}/health`).then((r) => r.json());
  if (!health.ok) throw new Error("Health check failed");

  await a.close();
  await c.close();
  await c2.close();
  await d.close();
  await close();
  console.log("relay tests passed");
}

main().catch(async (err) => {
  console.error(err);
  process.exitCode = 1;
  setTimeout(() => process.exit(1), 500).unref();
});
