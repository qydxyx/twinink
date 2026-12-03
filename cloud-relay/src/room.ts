import { DurableObject } from "cloudflare:workers";
import {
  MAX_PEERS,
  MAX_POINTS_PER_STROKE,
  cloneStroke,
  envelope,
  idleTtlMs,
  isValidCode,
  normalizeCode,
  now,
  parseMessage,
  roomCodeFromUrl,
  sanitizePoint,
  sanitizeStroke,
  trimLists,
  type Snapshot,
  type Stroke,
  type Wire,
} from "./protocol";

type SocketMeta = {
  authorId: string | null;
  codeFromUrl: string;
};

export class TwininkRoom extends DurableObject<Env> {
  private strokes: Stroke[] = [];
  private undone: Stroke[] = [];
  private lastActive = 0;
  private loaded = false;

  constructor(ctx: DurableObjectState, env: Env) {
    super(ctx, env);
    this.ctx.blockConcurrencyWhile(async () => {
      this.ctx.storage.sql.exec(`
        CREATE TABLE IF NOT EXISTS room_state (
          id INTEGER PRIMARY KEY CHECK (id = 1),
          snapshot TEXT NOT NULL,
          last_active INTEGER NOT NULL
        )
      `);
      await this.hydrate();
    });
  }

  async fetch(request: Request): Promise<Response> {
    const url = new URL(request.url);
    if (request.method === "POST" && url.pathname === "/__expire") {
      await this.ensureHydrated();
      this.lastActive = 0;
      await this.alarm();
      return Response.json({ ok: true, strokes: this.strokes.length });
    }
    if (request.headers.get("Upgrade") !== "websocket") {
      return new Response("Expected WebSocket\n", { status: 426 });
    }
    const pair = new WebSocketPair();
    const [client, server] = Object.values(pair);
    this.ctx.acceptWebSocket(server);
    this.setMeta(server, { authorId: null, codeFromUrl: roomCodeFromUrl(url.pathname, url.search) });
    return new Response(null, { status: 101, webSocket: client });
  }

  async webSocketMessage(ws: WebSocket, message: string | ArrayBuffer): Promise<void> {
    await this.ensureHydrated();
    const msg = parseMessage(message);
    if (!msg) {
      this.send(ws, "error", { code: "protocol_error", message: "Could not parse JSON message." });
      return;
    }
    if (msg.type === "hello") {
      await this.handleHello(ws, msg);
      return;
    }
    if (msg.type === "ping") {
      this.send(ws, "pong", { ackOf: msg.msgId, ts: now() });
      return;
    }
    const meta = this.meta(ws);
    if (!meta.authorId) {
      this.send(ws, "error", {
        code: "invalid_hello",
        message: "Send hello before other messages.",
        ackOf: msg.msgId,
      });
      return;
    }
    switch (msg.type) {
      case "stroke_begin":
        await this.handleStrokeBegin(ws, meta.authorId, msg);
        break;
      case "stroke_points":
        await this.handleStrokePoints(ws, meta.authorId, msg);
        break;
      case "stroke_end":
        await this.handleStrokeEnd(ws, meta.authorId, msg);
        break;
      case "undo":
        await this.handleUndo(ws, meta.authorId, msg);
        break;
      case "redo":
        await this.handleRedo(ws, meta.authorId, msg);
        break;
      case "clear":
        await this.handleClear(ws, meta.authorId, msg);
        break;
      case "resync":
        this.send(ws, "snapshot", { ackOf: msg.msgId, snapshot: this.snapshot() });
        break;
      case "pong":
      case "ack":
        break;
      default:
        this.send(ws, "error", {
          code: "unknown_type",
          message: `Unknown type: ${msg.type}`,
          ackOf: msg.msgId,
        });
    }
  }

  async webSocketClose(ws: WebSocket, code: number, reason: string): Promise<void> {
    await this.ensureHydrated();
    await this.detach(ws, "disconnect");
    try {
      ws.close(code, reason);
    } catch {
      // already closed
    }
    await this.scheduleExpiry();
  }

  async webSocketError(ws: WebSocket): Promise<void> {
    await this.ensureHydrated();
    await this.detach(ws, "error");
    await this.scheduleExpiry();
  }

  async alarm(): Promise<void> {
    await this.ensureHydrated();
    if (this.joinedSockets().length > 0) {
      await this.scheduleExpiry();
      return;
    }
    const ttl = idleTtlMs(this.env.IDLE_TTL_MS);
    if (now() - this.lastActive < ttl - 50) {
      await this.scheduleExpiry();
      return;
    }
    await this.ctx.storage.deleteAll();
    this.strokes = [];
    this.undone = [];
    this.lastActive = 0;
  }

  private async handleHello(ws: WebSocket, msg: Wire): Promise<void> {
    const authorId = typeof msg.authorId === "string" ? msg.authorId.trim() : "";
    const meta = this.meta(ws);
    const roomCode = normalizeCode((msg.roomCode as string) || meta.codeFromUrl);
    if (!authorId) {
      this.send(ws, "error", { code: "invalid_hello", message: "authorId is required", ackOf: msg.msgId });
      return;
    }
    if (!isValidCode(roomCode)) {
      this.send(ws, "error", {
        code: "bad_code",
        message: "Room code must be 4–8 characters (A–Z, 2–9, no I/L/O).",
        ackOf: msg.msgId,
      });
      return;
    }

    const existing = this.socketForAuthor(authorId);
    const isReconnect = !!(existing && existing !== ws);
    if (isReconnect && existing) {
      try {
        existing.close(4000, "replaced by reconnect");
      } catch {
        // ignore
      }
      this.setMeta(existing, { ...this.meta(existing), authorId: null });
    }

    const occupied = this.authorIds();
    if (!occupied.includes(authorId) && occupied.length >= MAX_PEERS) {
      this.send(ws, "error", {
        code: "room_full",
        message: "This room already has two people.",
        ackOf: msg.msgId,
      });
      return;
    }

    this.setMeta(ws, { authorId, codeFromUrl: roomCode });
    const peers = this.authorIds();
    this.send(ws, "welcome", {
      ackOf: msg.msgId,
      authorId,
      roomCode,
      peerCount: peers.length,
      peerIds: peers,
      snapshot: this.snapshot(),
    });
    if (!isReconnect) {
      this.broadcast(authorId, "peer_join", {
        authorId,
        peerCount: peers.length,
        peerIds: peers,
      });
    }
    this.lastActive = now();
    await this.persist();
    await this.scheduleExpiry();
  }

  private async handleStrokeBegin(ws: WebSocket, authorId: string, msg: Wire): Promise<void> {
    const stroke = sanitizeStroke(msg.stroke, authorId);
    if (!stroke) {
      this.send(ws, "error", { code: "protocol_error", message: "Invalid stroke_begin payload.", ackOf: msg.msgId });
      return;
    }
    const existing = this.strokes.find((s) => s.strokeId === stroke.strokeId);
    if (existing) {
      this.send(ws, "ack", { ackOf: msg.msgId, ofType: "stroke_begin" });
      return;
    }
    this.strokes.push(stroke);
    this.undone = this.undone.filter((s) => s.strokeId !== stroke.strokeId);
    trimLists(this.strokes, this.undone);
    this.broadcast(authorId, "stroke_begin", { stroke: cloneStroke(stroke) });
    this.send(ws, "ack", { ackOf: msg.msgId, ofType: "stroke_begin" });
    await this.persist();
  }

  private async handleStrokePoints(ws: WebSocket, authorId: string, msg: Wire): Promise<void> {
    const strokeId = typeof msg.strokeId === "string" ? msg.strokeId : "";
    const stroke = this.strokes.find((s) => s.strokeId === strokeId);
    if (!stroke) {
      this.send(ws, "error", { code: "unknown_stroke", message: "Unknown strokeId.", ackOf: msg.msgId });
      return;
    }
    if (stroke.authorId !== authorId) {
      this.send(ws, "error", { code: "not_author", message: "Only the author can append points.", ackOf: msg.msgId });
      return;
    }
    const incoming = Array.isArray(msg.points)
      ? msg.points.map(sanitizePoint).filter((p): p is NonNullable<typeof p> => !!p)
      : [];
    if (!incoming.length) {
      this.send(ws, "ack", { ackOf: msg.msgId, ofType: "stroke_points" });
      return;
    }
    const roomLeft = MAX_POINTS_PER_STROKE - stroke.points.length;
    const accepted = incoming.slice(0, Math.max(0, roomLeft));
    if (accepted.length) stroke.points.push(...accepted);
    this.broadcast(authorId, "stroke_points", { strokeId, authorId, points: accepted });
    this.send(ws, "ack", { ackOf: msg.msgId, ofType: "stroke_points" });
    await this.persist();
  }

  private async handleStrokeEnd(ws: WebSocket, authorId: string, msg: Wire): Promise<void> {
    const strokeId = typeof msg.strokeId === "string" ? msg.strokeId : "";
    const stroke = this.strokes.find((s) => s.strokeId === strokeId);
    if (!stroke) {
      this.send(ws, "error", { code: "unknown_stroke", message: "Unknown strokeId.", ackOf: msg.msgId });
      return;
    }
    if (stroke.authorId !== authorId) {
      this.send(ws, "error", { code: "not_author", message: "Only the author can end this stroke.", ackOf: msg.msgId });
      return;
    }
    stroke.endedAt = Number.isFinite(Number(msg.endedAt)) ? Number(msg.endedAt) : now();
    this.broadcast(authorId, "stroke_end", { strokeId, authorId, endedAt: stroke.endedAt });
    this.send(ws, "ack", { ackOf: msg.msgId, ofType: "stroke_end" });
    await this.persist();
  }

  private async handleUndo(ws: WebSocket, authorId: string, msg: Wire): Promise<void> {
    let target: Stroke | undefined;
    if (typeof msg.strokeId === "string" && msg.strokeId) {
      target = this.strokes.find((s) => s.strokeId === msg.strokeId);
      if (target && target.authorId !== authorId) {
        this.send(ws, "error", { code: "not_author", message: "You can only undo your own strokes.", ackOf: msg.msgId });
        return;
      }
    } else {
      for (let i = this.strokes.length - 1; i >= 0; i--) {
        const s = this.strokes[i];
        if (s.authorId === authorId && s.endedAt != null) {
          target = s;
          break;
        }
      }
    }
    if (!target) {
      this.send(ws, "ack", { ackOf: msg.msgId, ofType: "undo" });
      return;
    }
    this.strokes = this.strokes.filter((s) => s.strokeId !== target.strokeId);
    this.undone.push(cloneStroke(target));
    trimLists(this.strokes, this.undone);
    this.broadcast(authorId, "undo", { authorId, strokeId: target.strokeId });
    this.send(ws, "ack", { ackOf: msg.msgId, ofType: "undo", strokeId: target.strokeId });
    await this.persist();
  }

  private async handleRedo(ws: WebSocket, authorId: string, msg: Wire): Promise<void> {
    let target: Stroke | undefined;
    if (typeof msg.strokeId === "string" && msg.strokeId) {
      const idx = this.undone.findIndex((s) => s.strokeId === msg.strokeId);
      if (idx >= 0) target = this.undone[idx];
      if (target && target.authorId !== authorId) {
        this.send(ws, "error", { code: "not_author", message: "You can only redo your own strokes.", ackOf: msg.msgId });
        return;
      }
      if (idx >= 0) this.undone.splice(idx, 1);
    } else {
      for (let i = this.undone.length - 1; i >= 0; i--) {
        if (this.undone[i].authorId === authorId) {
          target = this.undone.splice(i, 1)[0];
          break;
        }
      }
    }
    if (!target) {
      this.send(ws, "ack", { ackOf: msg.msgId, ofType: "redo" });
      return;
    }
    if (!this.strokes.some((s) => s.strokeId === target.strokeId)) {
      this.strokes.push(target);
    }
    trimLists(this.strokes, this.undone);
    this.broadcast(authorId, "redo", { authorId, strokeId: target.strokeId, stroke: cloneStroke(target) });
    this.send(ws, "ack", { ackOf: msg.msgId, ofType: "redo", strokeId: target.strokeId });
    await this.persist();
  }

  private async handleClear(ws: WebSocket, authorId: string, msg: Wire): Promise<void> {
    this.strokes = [];
    this.undone = [];
    this.broadcast(authorId, "clear", { authorId });
    this.send(ws, "ack", { ackOf: msg.msgId, ofType: "clear" });
    await this.persist();
  }

  private send(ws: WebSocket, type: string, extra: Record<string, unknown> = {}): void {
    try {
      ws.send(envelope(type, extra));
    } catch {
      // socket already closing
    }
  }

  private broadcast(exceptAuthorId: string, type: string, extra: Record<string, unknown> = {}): void {
    const payload = envelope(type, extra);
    for (const socket of this.ctx.getWebSockets()) {
      const authorId = this.meta(socket).authorId;
      if (!authorId || authorId === exceptAuthorId) continue;
      try {
        socket.send(payload);
      } catch {
        // ignore
      }
    }
  }

  private async detach(ws: WebSocket, reason: string): Promise<void> {
    const authorId = this.meta(ws).authorId;
    if (!authorId) return;
    // Only emit leave if this socket is still the one attached to that author.
    const current = this.socketForAuthor(authorId);
    if (current && current !== ws) return;
    this.setMeta(ws, { ...this.meta(ws), authorId: null });
    const peers = this.authorIds();
    this.broadcast(authorId, "peer_leave", {
      authorId,
      peerCount: peers.length,
      peerIds: peers,
    });
    this.lastActive = now();
    await this.persist();
    void reason;
  }

  private snapshot(): Snapshot {
    return {
      strokes: this.strokes.map(cloneStroke),
      undone: this.undone.map(cloneStroke),
    };
  }

  private authorIds(): string[] {
    const ids: string[] = [];
    for (const socket of this.ctx.getWebSockets()) {
      const id = this.meta(socket).authorId;
      if (id && !ids.includes(id)) ids.push(id);
    }
    return ids;
  }

  private joinedSockets(): WebSocket[] {
    return this.ctx.getWebSockets().filter((ws) => !!this.meta(ws).authorId);
  }

  private socketForAuthor(authorId: string): WebSocket | null {
    for (const socket of this.ctx.getWebSockets()) {
      if (this.meta(socket).authorId === authorId) return socket;
    }
    return null;
  }

  private meta(ws: WebSocket): SocketMeta {
    const raw = ws.deserializeAttachment() as SocketMeta | null;
    return raw ?? { authorId: null, codeFromUrl: "" };
  }

  private setMeta(ws: WebSocket, meta: SocketMeta): void {
    ws.serializeAttachment(meta);
  }

  private async hydrate(): Promise<void> {
    if (this.loaded) return;
    const row = this.ctx.storage.sql
      .exec<{ snapshot: string; last_active: number }>(
        "SELECT snapshot, last_active FROM room_state WHERE id = 1",
      )
      .toArray()[0];
    if (row?.snapshot) {
      try {
        const snap = JSON.parse(row.snapshot) as Snapshot;
        this.strokes = Array.isArray(snap.strokes) ? snap.strokes : [];
        this.undone = Array.isArray(snap.undone) ? snap.undone : [];
      } catch {
        this.strokes = [];
        this.undone = [];
      }
      this.lastActive = Number(row.last_active) || 0;
    }
    this.loaded = true;
  }

  private async ensureHydrated(): Promise<void> {
    if (!this.loaded) await this.hydrate();
  }

  private async persist(): Promise<void> {
    this.lastActive = now();
    this.ctx.storage.sql.exec(
      "INSERT OR REPLACE INTO room_state (id, snapshot, last_active) VALUES (1, ?, ?)",
      JSON.stringify(this.snapshot()),
      this.lastActive,
    );
    await this.scheduleExpiry();
  }

  private async scheduleExpiry(): Promise<void> {
    const ttl = idleTtlMs(this.env.IDLE_TTL_MS);
    if (this.joinedSockets().length > 0) {
      await this.ctx.storage.setAlarm(now() + ttl);
      return;
    }
    const due = (this.lastActive || now()) + ttl;
    await this.ctx.storage.setAlarm(due);
  }
}
