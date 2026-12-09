import { DB_PATH } from "@/config";
import { openDatabase } from "@/db";
import { setupBilling } from "@/billing";
import { setupOrders } from "@/orders";
import { startServer } from "@/ws/server";

// ONE connection for the whole server; each module only uses its own tables.
const db = openDatabase(DB_PATH);
const orders = setupOrders({ db });
const billing = setupBilling(orders.service, { db });
const wss = startServer(3000);

function shutdown(): void {
  orders.stop();
  billing.stop();
  wss.close();
  db.close(); // last: nobody uses it after this
  process.exit(0);
}
process.on("SIGINT", shutdown);
process.on("SIGTERM", shutdown);
