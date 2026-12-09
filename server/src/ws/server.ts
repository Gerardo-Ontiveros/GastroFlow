import { WebSocketServer, WebSocket } from "ws";
import { MENU } from "@/orders/model";
import type { ErrorCode, Message, RegisterData, Role } from "@/types";

interface Client {
  role: Role;
  deviceId: string;
  waiterId?: string;
}

const ROLES: readonly Role[] = ["phone", "watch", "tv"];

/** Registered clients. Exported only so tests can inspect it. */
export const clients = new Map<WebSocket, Client>();

/** Sends a message to ONE socket, only if the connection is open. */
export function send(ws: WebSocket, message: Message): void {
  if (ws.readyState !== WebSocket.OPEN) return;
  ws.send(JSON.stringify(message));
}

/** Sends an `error` message (see PROTOCOL.md, section 2). */
export function sendError(
  ws: WebSocket,
  code: ErrorCode,
  message: string,
  requestId?: string,
): void {
  const reply: Message<{ code: ErrorCode; message: string }> = {
    type: "error",
    data: { code, message },
  };
  if (requestId !== undefined) reply.requestId = requestId;
  send(ws, reply);
}

/** Sends a message to every registered client with the given role. */
export function broadcast(role: Role, message: Message): void {
  for (const [ws, client] of clients) {
    if (client.role === role) send(ws, message);
  }
}

/** Sends a message only to the watches that belong to the given waiter. */
export function sendToWaiter(waiterId: string, message: Message): void {
  for (const [ws, client] of clients) {
    if (client.role === "watch" && client.waiterId === waiterId) {
      send(ws, message);
    }
  }
}

function isObject(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

/** Parses raw text into a Message, or returns null if it is not a valid one. */
function parse(raw: string): Message | null {
  let json: unknown;
  try {
    json = JSON.parse(raw);
  } catch {
    return null;
  }
  if (!isObject(json)) return null;
  if (typeof json.type !== "string") return null;
  if (!isObject(json.data)) return null;

  const message: Message = { type: json.type, data: json.data };
  if (typeof json.requestId === "string") message.requestId = json.requestId;
  return message;
}

/** Validates the `data` of a `register` message. Returns null if invalid. */
function parseRegister(data: unknown): RegisterData | null {
  if (!isObject(data)) return null;
  const { role, deviceId, waiterId } = data;

  if (typeof role !== "string" || !ROLES.includes(role as Role)) return null;
  if (typeof deviceId !== "string" || deviceId.trim() === "") return null;

  const needsWaiter = role === "phone" || role === "watch";
  if (needsWaiter && (typeof waiterId !== "string" || waiterId.trim() === "")) {
    return null;
  }

  const result: RegisterData = { role: role as Role, deviceId };
  if (typeof waiterId === "string" && waiterId !== "") result.waiterId = waiterId;
  return result;
}

function handleRegister(ws: WebSocket, msg: Message): void {
  const reg = parseRegister(msg.data);
  if (!reg) {
    sendError(
      ws,
      "INVALID_MESSAGE",
      "register needs a valid role, a deviceId and (for phone/watch) a waiterId",
      msg.requestId,
    );
    return;
  }

  // set() on an existing key replaces the value: no duplicates.
  clients.set(ws, reg);
  console.log(`[ws] registered role=${reg.role} deviceId=${reg.deviceId}`);

  // Orders and tables are empty until later steps.
  const data = {
    orders: [],
    tables: [],
    ...(reg.role === "phone" ? { menu: MENU } : {}),
  };
  const reply: Message = { type: "sync", data };
  if (msg.requestId !== undefined) reply.requestId = msg.requestId;
  send(ws, reply);
}

/** Starts the WebSocket server and returns it so callers can close it. */
export function startServer(port: number): WebSocketServer {
  const wss = new WebSocketServer({ port });

  wss.on("connection", (ws) => {
    console.log("[ws] client connected");

    ws.on("message", (raw) => {
      const text = raw.toString();
      console.log(`[ws] received: ${text}`);

      const msg = parse(text);
      if (!msg) {
        sendError(ws, "INVALID_MESSAGE", "Message must be JSON with a string type and an object data");
        return;
      }

      if (msg.type === "register") {
        handleRegister(ws, msg);
        return;
      }

      if (!clients.has(ws)) {
        sendError(ws, "NOT_REGISTERED", "Send register first", msg.requestId);
        return;
      }

      // order:new, order:status, ... will be wired here in steps 3 to 7.
    });

    ws.on("close", () => {
      const client = clients.get(ws);
      clients.delete(ws);
      console.log(
        client
          ? `[ws] disconnected role=${client.role} deviceId=${client.deviceId}`
          : "[ws] disconnected (unregistered)",
      );
    });
  });

  console.log(`[ws] GastroFlow listening on ws://localhost:${port}`);
  return wss;
}
