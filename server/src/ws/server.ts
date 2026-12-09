import { WebSocketServer, WebSocket } from "ws";
import type { Client, ErrorCode, Message, RegisterData, Role } from "@/types";
import { isObject } from "@/util/guards";

const ROLES: readonly Role[] = ["phone", "watch", "tv"];

/** Registered clients. Private: the rest of the code uses the functions below. */
const clients = new Map<WebSocket, Client>();

/** How many devices are registered right now. */
export function getClientCount(): number {
  return clients.size;
}

/** Data of a registered socket, or undefined if it has not registered. */
export function getClient(ws: WebSocket): Client | undefined {
  return clients.get(ws);
}

// ===== Sending =====

/** Sends a message to ONE socket, only if the connection is open. */
export function send(ws: WebSocket, message: Message): void {
  if (ws.readyState !== WebSocket.OPEN) return;
  ws.send(JSON.stringify(message));
}

/** Sends an `ack` (see PROTOCOL.md, section 2). `extra` is merged into `data`. */
export function sendAck(ws: WebSocket, requestId?: string, extra: Record<string, unknown> = {}): void {
  const reply: Message = { type: "ack", data: { ok: true, ...extra } };
  if (requestId !== undefined) reply.requestId = requestId;
  send(ws, reply);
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

/** Sends a message to every registered client, whatever its role. */
export function broadcastAll(message: Message): void {
  for (const ws of clients.keys()) send(ws, message);
}

/**
 * Sends a message only to the devices of the given waiter with the given role.
 * By default to their watches; billing uses role "phone" to reach their phones.
 * `except`: a socket that must not get it (e.g. the watch that caused the notice).
 */
export function sendToWaiter(waiterId: string, message: Message, role: Role = "watch", except?: WebSocket): void {
  for (const [ws, client] of clients) {
    if (ws !== except && client.role === role && client.waiterId === waiterId) {
      send(ws, message);
    }
  }
}

// ===== Handler router =====

/** What a handler receives: the socket, WHO sent it (already registered) and the message. */
export interface HandlerContext {
  ws: WebSocket;
  client: Client;
  msg: Message;
}

export type Handler = (ctx: HandlerContext) => void;

const handlers = new Map<string, Handler>();

/**
 * Registers the function that handles messages of a given `type`.
 * Registering the same type again replaces the previous handler.
 */
export function registerHandler(type: string, handler: Handler): void {
  handlers.set(type, handler);
}

// ===== Sync =====

/** Parts of the `sync` message. Each module contributes the parts it owns. */
export interface SyncData {
  orders: unknown[];
  tables: unknown[];
  menu?: unknown[];
  /** Server clock when the sync was built, so a device can correct its own clock. */
  serverTime: number;
  /** Watch only: the pending table requests of its waiter. */
  tableRequests?: unknown[];
  /** Watch only: orders of its waiter that were accepted and are still ready ("on the way"). */
  acceptedTasks?: unknown[];
}

export type SyncContributor = (client: Client) => Partial<SyncData>;

const syncContributors = new Map<string, SyncContributor>();

/**
 * Registers a function that fills part of the `sync` sent right after `register`.
 * `name` identifies the module (e.g. "orders"); registering it again replaces it.
 */
export function addSyncContributor(name: string, contributor: SyncContributor): void {
  syncContributors.set(name, contributor);
}

// ===== Parsing =====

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

  const data: SyncData = { orders: [], tables: [], serverTime: Date.now() };
  for (const contribute of syncContributors.values()) Object.assign(data, contribute(reg));

  const reply: Message = { type: "sync", data };
  if (msg.requestId !== undefined) reply.requestId = msg.requestId;
  send(ws, reply);
}

function dispatch(ws: WebSocket, client: Client, msg: Message): void {
  const handler = handlers.get(msg.type);
  if (!handler) {
    sendError(ws, "INVALID_MESSAGE", `Unknown message type: ${msg.type}`, msg.requestId);
    return;
  }
  try {
    handler({ ws, client, msg });
  } catch (error) {
    // A bug in one handler must never take the whole server down.
    console.error(`[ws] handler for ${msg.type} threw:`, error);
    sendError(ws, "INVALID_MESSAGE", "Could not process the message", msg.requestId);
  }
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

      const client = clients.get(ws);
      if (!client) {
        sendError(ws, "NOT_REGISTERED", "Send register first", msg.requestId);
        return;
      }

      dispatch(ws, client, msg);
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
