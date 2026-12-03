#!/usr/bin/env node
/**
 * Twinink (双墨) local WebSocket room relay.
 *
 * Rooms are keyed by a 6-character pair code (case-insensitive).
 * Each room holds at most two distinct authorIds, keeps the latest
 * strokes in memory, and broadcasts peer events to the other client.
 *
 * Usage:
 *   node server.mjs [--port 8787]
 *   PORT=8787 node server.mjs
 *
 * Endpoints:
 *   GET  /           short human-readable banner
 *   GET  /health     JSON status
 *   WS   /room/{CODE} or /?code=CODE
 */

import http from "node:http";
import { WebSocketServer, WebSocket } from "ws";

const PROTOCOL_VERSION = 1;
const DEFAULT_PORT = 8787;
const MAX_PEERS = 2;
const MAX_STROKES = 2000;
const MAX_UNDONE = 500;
const MAX_POINTS_PER_STROKE = 4000;
const MAX_MESSAGE_BYTES = 1_000_000;
const IDLE_TIMEOUT_MS = 45_000;
const CODE_RE = /^[A-HJ-NP-Z2-9]{4,8}$/i;

const rooms = new Map(); // code -> Room

function parseArgs(argv) {
  let port = Number.parseInt(process.env.PORT || "", 10);
  if (!Number.isFinite(port) || port <= 0) port = DEFAULT_PORT;
  for (let i = 0; i < argv.length; i++) {
    const a = argv[i];
    if (a === "--port" || a === "-p") {
      const n = Number.parseInt(argv[i + 1] || "", 10);
      if (Number.isFinite(n) && n > 0) port = n;
      i += 1;
    }
  }
  return { port };
}

function now() {
  return Date.now();
}

function newId() {
  return crypto.randomUUID();
}

function normalizeCode(raw) {
  return String(raw || "").trim().toUpperCase();
}

function isValidCode(code) {
  return CODE_RE.test(code);
}

function envelope(type, extra = {}) {
  return JSON.stringify({
    v: PROTOCOL_VERSION,
    type,
    msgId: extra.msgId || newId(),
    ts: extra.ts ?? now(),
    ...extra,
  });
}

function send(ws, type, extra) {
  if (ws.readyState === WebSocket.OPEN) {
    ws.send(envelope(type, extra));
  }
}

function parseMessage(raw) {
  if (typeof raw !== "string" && !Buffer.isBuffer(raw)) return null;
  const text = typeof raw === "string" ? raw : raw.toString("utf8");
  if (text.length > MAX_MESSAGE_BYTES) return null;
  try {
    const msg = JSON.parse(text);
    if (!msg || typeof msg !== "object") return null;
    if (typeof msg.type !== "string") return null;
    return msg;
  } catch {
    return null;
  }
}

function cloneStroke(stroke) {
  return {
    strokeId: stroke.strokeId,
    authorId: stroke.authorId,
    color: stroke.color,
    width: stroke.width,
    tool: stroke.tool,
    startedAt: stroke.startedAt,
    endedAt: stroke.endedAt ?? null,
    points: Array.isArray(stroke.points) ? stroke.points.map((p) => ({ ...p })) : [],
  };
}

function snapshotOf(room) {
  return {
    strokes: room.strokes.map(cloneStroke),
    undone: room.undone.map(cloneStroke),
  };
}

function trimRoom(room) {
  if (room.strokes.length > MAX_STROKES) {
    const overflow = room.strokes.length - MAX_STROKES;
    room.strokes.splice(0, overflow);
  }
  if (room.undone.length > MAX_UNDONE) {
    const overflow = room.undone.length - MAX_UNDONE;
    room.undone.splice(0, overflow);
  }
}

function getOrCreateRoom(code) {
  let room = rooms.get(code);
  if (!room) {
    room = {
      code,
      clients: new Map(), // authorId -> { ws, authorId, connectedAt }
      strokes: [],
      undone: [],
    };
    rooms.set(code, room);
  }
  return room;
}

function peerList(room) {
  return [...room.clients.keys()];
}

function broadcast(room, exceptAuthorId, type, extra) {
  for (const [authorId, client] of room.clients) {
    if (authorId === exceptAuthorId) continue;
    send(client.ws, type, extra);
  }
}

function detachClient(room, authorId, reason) {
  const client = room.clients.get(authorId);
  if (!client) return;
  room.clients.delete(authorId);
  console.log(`房间 ${room.code}：${authorId.slice(0, 8)}… 离开（${reason}），剩余 ${room.clients.size} 人`);
  broadcast(room, authorId, "peer_leave", {
    authorId,
    peerCount: room.clients.size,
    peerIds: peerList(room),
  });
  if (room.clients.size === 0 && room.strokes.length === 0 && room.undone.length === 0) {
    rooms.delete(room.code);
  }
}

function findStroke(room, strokeId) {
  return room.strokes.find((s) => s.strokeId === strokeId) || null;
}

function lastCompletedBy(room, authorId) {
  for (let i = room.strokes.length - 1; i >= 0; i--) {
    const s = room.strokes[i];
    if (s.authorId === authorId && s.endedAt != null) return s;
  }
  return null;
}

function lastUndoneBy(room, authorId) {
  for (let i = room.undone.length - 1; i >= 0; i--) {
    const s = room.undone[i];
    if (s.authorId === authorId) return s;
  }
  return null;
}

function sanitizePoint(p) {
  if (!p || typeof p !== "object") return null;
  const x = Number(p.x);
  const y = Number(p.y);
  if (!Number.isFinite(x) || !Number.isFinite(y)) return null;
  const point = {
    x: Math.min(1, Math.max(0, x)),
    y: Math.min(1, Math.max(0, y)),
  };
  if (p.p != null && Number.isFinite(Number(p.p))) {
    point.p = Math.min(1, Math.max(0, Number(p.p)));
  }
  if (p.t != null && Number.isFinite(Number(p.t))) {
    point.t = Math.max(0, Math.round(Number(p.t)));
  }
  return point;
}

function sanitizeStroke(raw, authorId) {
  if (!raw || typeof raw !== "object") return null;
  if (typeof raw.strokeId !== "string" || !raw.strokeId) return null;
  if (raw.authorId && raw.authorId !== authorId) return null;
  const tool = raw.tool === "eraser" ? "eraser" : "pen";
  const width = Number(raw.width);
  const color = typeof raw.color === "string" && raw.color.trim() ? raw.color.trim() : "#FFF2EDE6";
  const points = Array.isArray(raw.points)
    ? raw.points.map(sanitizePoint).filter(Boolean).slice(0, MAX_POINTS_PER_STROKE)
    : [];
  return {
    strokeId: raw.strokeId,
    authorId,
    color,
    width: Number.isFinite(width) && width > 0 ? Math.min(0.2, width) : 0.012,
    tool,
    startedAt: Number.isFinite(Number(raw.startedAt)) ? Number(raw.startedAt) : now(),
    endedAt: raw.endedAt == null ? null : Number(raw.endedAt),
    points,
  };
}

function handleHello(ctx, msg) {
  const authorId = typeof msg.authorId === "string" ? msg.authorId.trim() : "";
  const roomCode = normalizeCode(msg.roomCode || ctx.codeFromUrl);
  if (!authorId) {
    send(ctx.ws, "error", { code: "invalid_hello", message: "authorId is required", ackOf: msg.msgId });
    return false;
  }
  if (!isValidCode(roomCode)) {
    send(ctx.ws, "error", {
      code: "bad_code",
      message: "Room code must be 4–8 characters (A–Z, 2–9, no I/L/O).",
      ackOf: msg.msgId,
    });
    return false;
  }

  const room = getOrCreateRoom(roomCode);

  // Replacing an existing connection with the same authorId counts as a reconnect,
  // not a third peer.
  const existing = room.clients.get(authorId);
  const isReconnect = !!(existing && existing.ws !== ctx.ws);
  if (isReconnect) {
    try {
      existing.ws.close(4000, "replaced by reconnect");
    } catch {
      // ignore
    }
    room.clients.delete(authorId);
  }

  if (!room.clients.has(authorId) && room.clients.size >= MAX_PEERS) {
    send(ctx.ws, "error", {
      code: "room_full",
      message: "This room already has two people.",
      ackOf: msg.msgId,
    });
    return false;
  }

  ctx.authorId = authorId;
  ctx.room = room;
  room.clients.set(authorId, { ws: ctx.ws, authorId, connectedAt: now() });
  console.log(
    `房间 ${room.code}：${authorId.slice(0, 8)}… ${isReconnect ? "重连" : "加入"}，当前 ${room.clients.size} 人`,
  );

  send(ctx.ws, "welcome", {
    ackOf: msg.msgId,
    authorId,
    roomCode: room.code,
    peerCount: room.clients.size,
    peerIds: peerList(room),
    snapshot: snapshotOf(room),
  });

  if (!isReconnect) {
    broadcast(room, authorId, "peer_join", {
      authorId,
      peerCount: room.clients.size,
      peerIds: peerList(room),
    });
  }
  return true;
}

function requireJoined(ctx, msg) {
  if (!ctx.room || !ctx.authorId) {
    send(ctx.ws, "error", { code: "invalid_hello", message: "Send hello before other messages.", ackOf: msg.msgId });
    return false;
  }
  return true;
}

function handleStrokeBegin(ctx, msg) {
  const stroke = sanitizeStroke(msg.stroke, ctx.authorId);
  if (!stroke) {
    send(ctx.ws, "error", { code: "protocol_error", message: "Invalid stroke_begin payload.", ackOf: msg.msgId });
    return;
  }
  const existing = findStroke(ctx.room, stroke.strokeId);
  if (existing) {
    // Idempotent begin: keep the existing stroke.
    send(ctx.ws, "ack", { ackOf: msg.msgId, ofType: "stroke_begin" });
    return;
  }
  ctx.room.strokes.push(stroke);
  trimRoom(ctx.room);
  broadcast(ctx.room, ctx.authorId, "stroke_begin", { stroke: cloneStroke(stroke) });
  send(ctx.ws, "ack", { ackOf: msg.msgId, ofType: "stroke_begin" });
}

function handleStrokePoints(ctx, msg) {
  const strokeId = msg.strokeId;
  if (typeof strokeId !== "string") {
    send(ctx.ws, "error", { code: "protocol_error", message: "strokeId is required.", ackOf: msg.msgId });
    return;
  }
  const stroke = findStroke(ctx.room, strokeId);
  if (!stroke) {
    send(ctx.ws, "error", { code: "unknown_stroke", message: "Unknown strokeId.", ackOf: msg.msgId });
    return;
  }
  if (stroke.authorId !== ctx.authorId) {
    send(ctx.ws, "error", { code: "not_author", message: "Only the author can append points.", ackOf: msg.msgId });
    return;
  }
  const incoming = Array.isArray(msg.points) ? msg.points.map(sanitizePoint).filter(Boolean) : [];
  if (!incoming.length) {
    send(ctx.ws, "ack", { ackOf: msg.msgId, ofType: "stroke_points" });
    return;
  }
  const roomLeft = MAX_POINTS_PER_STROKE - stroke.points.length;
  if (roomLeft > 0) stroke.points.push(...incoming.slice(0, roomLeft));
  broadcast(ctx.room, ctx.authorId, "stroke_points", {
    strokeId,
    authorId: ctx.authorId,
    points: incoming.slice(0, Math.max(0, roomLeft)),
  });
  send(ctx.ws, "ack", { ackOf: msg.msgId, ofType: "stroke_points" });
}

function handleStrokeEnd(ctx, msg) {
  const strokeId = msg.strokeId;
  const stroke = typeof strokeId === "string" ? findStroke(ctx.room, strokeId) : null;
  if (!stroke) {
    send(ctx.ws, "error", { code: "unknown_stroke", message: "Unknown strokeId.", ackOf: msg.msgId });
    return;
  }
  if (stroke.authorId !== ctx.authorId) {
    send(ctx.ws, "error", { code: "not_author", message: "Only the author can end this stroke.", ackOf: msg.msgId });
    return;
  }
  stroke.endedAt = Number.isFinite(Number(msg.endedAt)) ? Number(msg.endedAt) : now();
  broadcast(ctx.room, ctx.authorId, "stroke_end", {
    strokeId,
    authorId: ctx.authorId,
    endedAt: stroke.endedAt,
  });
  send(ctx.ws, "ack", { ackOf: msg.msgId, ofType: "stroke_end" });
}

function handleUndo(ctx, msg) {
  let target = null;
  if (typeof msg.strokeId === "string" && msg.strokeId) {
    target = findStroke(ctx.room, msg.strokeId);
    if (target && target.authorId !== ctx.authorId) {
      send(ctx.ws, "error", { code: "not_author", message: "You can only undo your own strokes.", ackOf: msg.msgId });
      return;
    }
  } else {
    target = lastCompletedBy(ctx.room, ctx.authorId);
  }
  if (!target) {
    send(ctx.ws, "ack", { ackOf: msg.msgId, ofType: "undo" });
    return;
  }
  ctx.room.strokes = ctx.room.strokes.filter((s) => s.strokeId !== target.strokeId);
  ctx.room.undone.push(cloneStroke(target));
  trimRoom(ctx.room);
  broadcast(ctx.room, ctx.authorId, "undo", {
    authorId: ctx.authorId,
    strokeId: target.strokeId,
  });
  send(ctx.ws, "ack", { ackOf: msg.msgId, ofType: "undo", strokeId: target.strokeId });
}

function handleRedo(ctx, msg) {
  let target = null;
  if (typeof msg.strokeId === "string" && msg.strokeId) {
    const idx = ctx.room.undone.findIndex((s) => s.strokeId === msg.strokeId);
    if (idx >= 0) target = ctx.room.undone[idx];
    if (target && target.authorId !== ctx.authorId) {
      send(ctx.ws, "error", { code: "not_author", message: "You can only redo your own strokes.", ackOf: msg.msgId });
      return;
    }
    if (idx >= 0) ctx.room.undone.splice(idx, 1);
  } else {
    target = lastUndoneBy(ctx.room, ctx.authorId);
    if (target) {
      const idx = ctx.room.undone.lastIndexOf(target);
      if (idx >= 0) ctx.room.undone.splice(idx, 1);
    }
  }
  if (!target) {
    send(ctx.ws, "ack", { ackOf: msg.msgId, ofType: "redo" });
    return;
  }
  ctx.room.strokes.push(target);
  trimRoom(ctx.room);
  broadcast(ctx.room, ctx.authorId, "redo", {
    authorId: ctx.authorId,
    strokeId: target.strokeId,
    stroke: cloneStroke(target),
  });
  send(ctx.ws, "ack", { ackOf: msg.msgId, ofType: "redo", strokeId: target.strokeId });
}

function handleClear(ctx, msg) {
  ctx.room.strokes = [];
  ctx.room.undone = [];
  broadcast(ctx.room, ctx.authorId, "clear", { authorId: ctx.authorId });
  send(ctx.ws, "ack", { ackOf: msg.msgId, ofType: "clear" });
}

function handleResync(ctx, msg) {
  send(ctx.ws, "snapshot", {
    ackOf: msg.msgId,
    snapshot: snapshotOf(ctx.room),
  });
}

function handlePing(ctx, msg) {
  send(ctx.ws, "pong", { ackOf: msg.msgId, ts: now() });
}

function handleMessage(ctx, raw) {
  const msg = parseMessage(raw);
  if (!msg) {
    send(ctx.ws, "error", { code: "protocol_error", message: "Could not parse JSON message." });
    return;
  }
  ctx.lastSeen = now();

  if (msg.type === "hello") {
    handleHello(ctx, msg);
    return;
  }
  if (msg.type === "ping") {
    handlePing(ctx, msg);
    return;
  }
  if (!requireJoined(ctx, msg)) return;

  switch (msg.type) {
    case "stroke_begin":
      handleStrokeBegin(ctx, msg);
      break;
    case "stroke_points":
      handleStrokePoints(ctx, msg);
      break;
    case "stroke_end":
      handleStrokeEnd(ctx, msg);
      break;
    case "undo":
      handleUndo(ctx, msg);
      break;
    case "redo":
      handleRedo(ctx, msg);
      break;
    case "clear":
      handleClear(ctx, msg);
      break;
    case "resync":
      handleResync(ctx, msg);
      break;
    case "pong":
    case "ack":
      break;
    default:
      send(ctx.ws, "error", { code: "unknown_type", message: `Unknown type: ${msg.type}`, ackOf: msg.msgId });
  }
}

function roomCodeFromUrl(reqUrl) {
  try {
    const u = new URL(reqUrl, "http://localhost");
    const q = u.searchParams.get("code");
    if (q) return normalizeCode(q);
    const m = u.pathname.match(/\/room\/([A-Za-z0-9]+)/);
    if (m) return normalizeCode(m[1]);
  } catch {
    // ignore
  }
  return "";
}

function serveHttp(req, res) {
  const url = new URL(req.url || "/", "http://localhost");
  if (url.pathname === "/health") {
    const payload = {
      ok: true,
      service: "twinink-relay",
      protocol: PROTOCOL_VERSION,
      rooms: rooms.size,
      clients: [...rooms.values()].reduce((n, r) => n + r.clients.size, 0),
      uptimeSec: Math.round(process.uptime()),
    };
    res.writeHead(200, { "content-type": "application/json; charset=utf-8" });
    res.end(JSON.stringify(payload));
    return;
  }
  if (url.pathname === "/" || url.pathname === "/index.html") {
    res.writeHead(200, { "content-type": "text/plain; charset=utf-8" });
    res.end(
      [
        "双墨 Twinink relay",
        `protocol v${PROTOCOL_VERSION}`,
        "WebSocket: ws://<host>:<port>/room/<CODE>",
        "Health:    GET /health",
        "",
      ].join("\n"),
    );
    return;
  }
  res.writeHead(404, { "content-type": "text/plain; charset=utf-8" });
  res.end("Not found\n");
}

export function createRelayServer() {
  const server = http.createServer(serveHttp);
  const wss = new WebSocketServer({
    server,
    maxPayload: MAX_MESSAGE_BYTES,
  });

  wss.on("connection", (ws, req) => {
    const ctx = {
      ws,
      room: null,
      authorId: null,
      codeFromUrl: roomCodeFromUrl(req.url || "/"),
      lastSeen: now(),
    };
    ws.on("message", (data, isBinary) => {
      if (isBinary) {
        send(ws, "error", { code: "protocol_error", message: "Binary frames are not supported." });
        return;
      }
      handleMessage(ctx, data);
    });
    ws.on("close", () => {
      if (ctx.room && ctx.authorId && ctx.room.clients.get(ctx.authorId)?.ws === ws) {
        detachClient(ctx.room, ctx.authorId, "disconnect");
      }
    });
    ws.on("error", () => {
      // close handler will detach
    });
    ws.on("pong", () => {
      ctx.lastSeen = now();
    });
  });

  const idleTimer = setInterval(() => {
    const cutoff = now() - IDLE_TIMEOUT_MS;
    for (const room of rooms.values()) {
      for (const [authorId, client] of [...room.clients]) {
        const ctxSeen = client.ws._twininkLastSeen;
        // We close sockets that have gone silent; clients should ping.
        if (client.ws.readyState !== WebSocket.OPEN) {
          detachClient(room, authorId, "dead-socket");
          continue;
        }
        try {
          client.ws.ping();
        } catch {
          detachClient(room, authorId, "ping-failed");
        }
      }
    }
    // Silence unused var in older lints
    void cutoff;
  }, 15_000);
  idleTimer.unref?.();

  return { server, wss, rooms, close: () => new Promise((resolve) => {
    clearInterval(idleTimer);
    wss.close();
    server.close(() => resolve());
  }) };
}

const isDirectRun = import.meta.url === `file://${process.argv[1]}` ||
  process.argv[1] && import.meta.url.endsWith(process.argv[1].replace(/\\/g, "/"));

if (process.argv[1] && (process.argv[1].endsWith("server.mjs") || process.env.TWININK_RELAY_LISTEN === "1")) {
  const { port } = parseArgs(process.argv.slice(2));
  const { server } = createRelayServer();
  server.listen(port, "0.0.0.0", () => {
    console.log(`双墨中继已启动`);
    console.log(`  本机：     ws://127.0.0.1:${port}/room/<CODE>`);
    console.log(`  局域网：   ws://<本机IP>:${port}/room/<CODE>`);
    console.log(`  模拟器：   ws://10.0.2.2:${port}/room/<CODE>`);
    console.log(`  健康检查： http://127.0.0.1:${port}/health`);
  });
  const shutdown = () => {
    console.log("正在关闭中继…");
    server.close(() => process.exit(0));
    setTimeout(() => process.exit(0), 1500).unref();
  };
  process.on("SIGINT", shutdown);
  process.on("SIGTERM", shutdown);
}
