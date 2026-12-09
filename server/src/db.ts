import fs from "node:fs";
import path from "node:path";
import { DatabaseSync } from "node:sqlite";

/**
 * The ONE SQLite connection of the server, shared by orders/ and billing/.
 * Each module still keeps its own tables and its own repository (the only files with SQL);
 * they only share the connection and the transaction helper.
 *
 * Everything is synchronous on purpose: see docs/bloque-2-pedidos.pdf (concurrency).
 */
export interface Database {
  /** The raw connection, for repositories to prepare their statements. */
  readonly connection: DatabaseSync;
  /**
   * Runs `fn` inside BEGIN IMMEDIATE / COMMIT (ROLLBACK if it throws). `fn` must be synchronous.
   * A call made while another transaction is open JOINS it instead of opening a second one:
   * SQLite allows only one transaction per connection.
   */
  transaction<T>(fn: () => T): T;
  close(): void;
}

/** Opens (or creates) the database file. Whoever opens it is the one who closes it. */
export function openDatabase(dbPath: string): Database {
  fs.mkdirSync(path.dirname(dbPath), { recursive: true });
  const connection = new DatabaseSync(dbPath);
  connection.exec("PRAGMA foreign_keys = ON");

  let depth = 0; // > 0 while a transaction is open

  return {
    connection,

    transaction<T>(fn: () => T): T {
      if (depth > 0) {
        // Nested call: it is part of the outer transaction, which commits or rolls back everything.
        depth++;
        try {
          const result = fn();
          if (result instanceof Promise) {
            throw new Error("transaction callback must be synchronous (no async/await)");
          }
          return result;
        } finally {
          depth--;
        }
      }
      connection.exec("BEGIN IMMEDIATE");
      depth = 1;
      try {
        const result = fn();
        if (result instanceof Promise) {
          throw new Error("transaction callback must be synchronous (no async/await)");
        }
        connection.exec("COMMIT");
        return result;
      } catch (error) {
        connection.exec("ROLLBACK");
        throw error;
      } finally {
        depth = 0;
      }
    },

    close() {
      connection.close();
    },
  };
}
