export const PROTOCOL_VERSION = 1;
export const MAX_PEERS = 2;
export const MAX_STROKES = 2000;
export const MAX_UNDONE = 500;
export const MAX_POINTS_PER_STROKE = 4000;
export const MAX_MESSAGE_BYTES = 1_000_000;
export const DEFAULT_IDLE_TTL_MS = 24 * 60 * 60 * 1000;
export const CODE_RE = /^[A-HJ-NP-Z2-9]{4,8}$/i;

export type Point = {
  x: number;
  y: number;
  p?: number;
  t?: number;
};

export type Stroke = {
  strokeId: string;
  authorId: string;
  color: string;
  width: number;
  tool: "pen" | "eraser";
  startedAt: number;
  endedAt: number | null;
  points: Point[];
};

export type Snapshot = {
  strokes: Stroke[];
  undone: Stroke[];
};

export type Wire = {
  v?: number;
  type: string;
  msgId?: string;
  ts?: number;
  [key: string]: unknown;
};

export function now(): number {
  return Date.now();
}

export function newId(): string {
  return crypto.randomUUID();
}

export function normalizeCode(raw: unknown): string {
  return String(raw || "").trim().toUpperCase();
}

export function isValidCode(code: string): boolean {
  return CODE_RE.test(code);
}

export function roomCodeFromUrl(pathname: string, search: string): string {
  const params = new URLSearchParams(search.startsWith("?") ? search.slice(1) : search);
  const q = params.get("code");
  if (q) return normalizeCode(q);
  const m = pathname.match(/\/room\/([A-Za-z0-9]+)/);
  if (m) return normalizeCode(m[1]);
  return "";
}

export function envelope(type: string, extra: Record<string, unknown> = {}): string {
  const { msgId, ts, ...rest } = extra;
  return JSON.stringify({
    v: PROTOCOL_VERSION,
    type,
    msgId: typeof msgId === "string" && msgId ? msgId : newId(),
    ts: typeof ts === "number" ? ts : now(),
    ...rest,
  });
}

export function parseMessage(raw: string | ArrayBuffer): Wire | null {
  if (typeof raw !== "string") return null;
  if (raw.length > MAX_MESSAGE_BYTES) return null;
  try {
    const msg = JSON.parse(raw) as Wire;
    if (!msg || typeof msg !== "object" || typeof msg.type !== "string") return null;
    return msg;
  } catch {
    return null;
  }
}

export function cloneStroke(stroke: Stroke): Stroke {
  return {
    ...stroke,
    points: stroke.points.map((p) => ({ ...p })),
  };
}

export function sanitizePoint(p: unknown): Point | null {
  if (!p || typeof p !== "object") return null;
  const rec = p as Record<string, unknown>;
  const x = Number(rec.x);
  const y = Number(rec.y);
  if (!Number.isFinite(x) || !Number.isFinite(y)) return null;
  const point: Point = {
    x: Math.min(1, Math.max(0, x)),
    y: Math.min(1, Math.max(0, y)),
  };
  if (rec.p != null && Number.isFinite(Number(rec.p))) {
    point.p = Math.min(1, Math.max(0, Number(rec.p)));
  }
  if (rec.t != null && Number.isFinite(Number(rec.t))) {
    point.t = Math.max(0, Math.round(Number(rec.t)));
  }
  return point;
}

export function sanitizeStroke(raw: unknown, authorId: string): Stroke | null {
  if (!raw || typeof raw !== "object") return null;
  const rec = raw as Record<string, unknown>;
  if (typeof rec.strokeId !== "string" || !rec.strokeId) return null;
  if (rec.authorId && rec.authorId !== authorId) return null;
  const tool = rec.tool === "eraser" ? "eraser" : "pen";
  const width = Number(rec.width);
  const color =
    typeof rec.color === "string" && rec.color.trim() ? rec.color.trim() : "#FFF2EDE6";
  const points = Array.isArray(rec.points)
    ? rec.points.map(sanitizePoint).filter((p): p is Point => !!p).slice(0, MAX_POINTS_PER_STROKE)
    : [];
  return {
    strokeId: rec.strokeId,
    authorId,
    color,
    width: Number.isFinite(width) && width > 0 ? Math.min(0.2, width) : 0.012,
    tool,
    startedAt: Number.isFinite(Number(rec.startedAt)) ? Number(rec.startedAt) : now(),
    endedAt: rec.endedAt == null ? null : Number(rec.endedAt),
    points,
  };
}

export function trimLists(strokes: Stroke[], undone: Stroke[]): void {
  if (strokes.length > MAX_STROKES) strokes.splice(0, strokes.length - MAX_STROKES);
  if (undone.length > MAX_UNDONE) undone.splice(0, undone.length - MAX_UNDONE);
}

export function idleTtlMs(raw: string | undefined): number {
  const n = Number.parseInt(raw || "", 10);
  return Number.isFinite(n) && n > 0 ? n : DEFAULT_IDLE_TTL_MS;
}
