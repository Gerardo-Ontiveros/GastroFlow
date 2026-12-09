import fs from "node:fs";
import { DB_PATH } from "@/config";

// Deletes the database (and SQLite side files). The next start seeds a clean inventory.
for (const suffix of ["", "-wal", "-shm", "-journal"]) {
  fs.rmSync(DB_PATH + suffix, { force: true });
}
console.log(`Deleted ${DB_PATH}`);
