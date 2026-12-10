import type { Database } from "@/db";
import { TABLE_LAYOUT } from "@/billing/model";
import { createBillingRepository } from "@/billing/repository";
import { createBillingService, type BillingService, type OrdersPort } from "@/billing/service";
import { registerBillingHandlers } from "@/billing/handlers";
import { addSyncContributor, broadcast, sendToWaiter } from "@/ws/server";
import type { OrderRules } from "@/orders/service";
import type { Order } from "@/types";

export interface BillingOptions {
  /** The SAME connection that orders/ uses (src/db.ts). Billing never closes it. */
  db: Database;
}

/** What billing needs from the orders module: read orders, hear about them and set its rules. */
export interface OrdersSource extends OrdersPort {
  onOrderCreated(listener: (order: Order) => void): void;
  onOrderChanged(listener: (order: Order) => void): void;
  setRules(rules: OrderRules): void;
}

export interface BillingModule {
  service: BillingService;
  /** Nothing to release today (no timers, shared connection); kept so index.ts treats modules alike. */
  stop(): void;
}

/** Wires the whole billing block: database, service, handlers, sync and the order listener. */
export function setupBilling(orders: OrdersSource, options: BillingOptions): BillingModule {
  const repo = createBillingRepository(options.db);
  repo.seedTablesIfEmpty(TABLE_LAYOUT);

  const service = createBillingService(repo, orders, {
    onTableChanged: (table, previousWaiterId) => {
      const message = { type: "table:status", data: { table } };
      broadcast("phone", message);
      // Also the watch of the waiter who serves the table, or who served it if it was just
      // freed: a paid table closes its pending requests on that watch.
      const waiterId = table.waiterId ?? previousWaiterId;
      if (waiterId !== null) sendToWaiter(waiterId, message);
    },
  });

  registerBillingHandlers(service);
  addSyncContributor("billing", (client) => service.getSyncData(client));
  orders.onOrderCreated((order) => service.handleOrderCreated(order));
  orders.onOrderChanged((order) => service.handleOrderChanged(order));
  orders.setRules(service.orderRules);

  return {
    service,
    stop() {
      // The shared connection is closed by its owner (src/index.ts).
    },
  };
}
