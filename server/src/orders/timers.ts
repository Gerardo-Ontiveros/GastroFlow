import type { Order } from "@/types";

export interface LateWatcherOptions {
  getPreparing: () => Order[];
  onLate: (orderId: string, minutesLate: number) => void;
  /** 1 = real time. 60 = one estimated minute lasts one second. */
  timeScale: number;
  intervalMs: number;
  now?: () => number;
}

/**
 * ONE interval for all orders. On each tick it looks at the `preparing` orders and
 * reports each late one a single time. Returns a function that stops the interval.
 */
export function startLateWatcher(options: LateWatcherOptions): () => void {
  const { getPreparing, onLate, timeScale, intervalMs, now = Date.now } = options;
  const notified = new Set<string>();

  const timer = setInterval(() => {
    const preparing = getPreparing();
    const stillPreparing = new Set(preparing.map((order) => order.id));
    for (const id of notified) if (!stillPreparing.has(id)) notified.delete(id);

    for (const order of preparing) {
      if (order.startedAt === null || notified.has(order.id)) continue;
      const elapsedMs = (now() - order.startedAt) * timeScale; // "simulated" time
      const allowedMs = order.estimatedMinutes * 60_000;
      if (elapsedMs <= allowedMs) continue;

      notified.add(order.id);
      onLate(order.id, Math.max(1, Math.ceil((elapsedMs - allowedMs) / 60_000)));
    }
  }, intervalMs);

  return () => clearInterval(timer);
}
