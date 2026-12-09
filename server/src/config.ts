import path from "node:path";

/** Default location of the SQLite database (server/data/gastroflow.db). */
export const DB_PATH = path.resolve(import.meta.dirname, "..", "data", "gastroflow.db");

/** How often the late-order watcher runs, in milliseconds. */
export const LATE_CHECK_INTERVAL_MS = 5000;

/** TIME_SCALE env var: with 60, one estimated minute lasts one second. Default 1. */
export function readTimeScale(raw: string | undefined = process.env.TIME_SCALE): number {
  const value = Number(raw);
  return raw !== undefined && Number.isFinite(value) && value > 0 ? value : 1;
}
