import { PROTOCOL_VERSION, idleTtlMs, isValidCode, normalizeCode, roomCodeFromUrl } from "./protocol";
import { TwininkRoom } from "./room";

export { TwininkRoom };

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    const url = new URL(request.url);
    if (request.method === "GET" && (url.pathname === "/health" || url.pathname === "/health/")) {
      return Response.json({
        ok: true,
        service: "twinink-relay",
        protocol: PROTOCOL_VERSION,
        transport: "durable-object",
        idleTtlMs: idleTtlMs(env.IDLE_TTL_MS),
        testHooks: env.TEST_HOOKS === "1",
      });
    }
    if (request.method === "GET" && (url.pathname === "/" || url.pathname === "/index.html")) {
      return new Response(
        [
          "双墨 Twinink cloud relay",
          `protocol v${PROTOCOL_VERSION}`,
          "WebSocket: wss://<host>/room/<CODE>",
          "Health:    GET /health",
          "",
        ].join("\n"),
        { headers: { "content-type": "text/plain; charset=utf-8" } },
      );
    }

    if (env.TEST_HOOKS === "1" && request.method === "POST") {
      const m = url.pathname.match(/^\/__test\/expire\/([A-Za-z0-9]+)$/);
      if (m) {
        const code = normalizeCode(m[1]);
        if (!isValidCode(code)) {
          return Response.json({ ok: false, error: "bad_code" }, { status: 400 });
        }
        const id = env.TWININK_ROOM.idFromName(code);
        return env.TWININK_ROOM.get(id).fetch(new Request("https://twinink-room/__expire", { method: "POST" }));
      }
    }

    const code = roomCodeFromUrl(url.pathname, url.search);
    if (!code || !isValidCode(code)) {
      return new Response("Missing or invalid room code. Use /room/<CODE>.\n", {
        status: 400,
        headers: { "content-type": "text/plain; charset=utf-8" },
      });
    }

    const id = env.TWININK_ROOM.idFromName(code);
    const stub = env.TWININK_ROOM.get(id);
    return stub.fetch(request);
  },
} satisfies ExportedHandler<Env>;
