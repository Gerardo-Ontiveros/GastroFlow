import { setupBilling } from "@/billing";
import { setupOrders } from "@/orders";
import { startServer } from "@/ws/server";

const orders = setupOrders();
const billing = setupBilling(orders.service);
const wss = startServer(3000);

function shutdown(): void {
  orders.stop();
  billing.stop();
  wss.close();
  process.exit(0);
}
process.on("SIGINT", shutdown);
process.on("SIGTERM", shutdown);
