import { spawn, type ChildProcess, type SpawnOptions } from "node:child_process";
import { basename } from "node:path";

/** Executable basenames the launcher is allowed to spawn (security allowlist). */
export const JAVA_ALLOWLIST = ["java", "javaw", "java.exe", "javaw.exe"];
export const GRADLEW_ALLOWLIST = ["gradlew", "gradlew.bat"];
export const SERVER_SCRIPT_ALLOWLIST = ["run.bat", "run.sh"];

/**
 * Allowlist guard for spawned programs: config/user-controlled paths must
 * never reach spawn() unchecked. Throws a clear Error when basename(p) is
 * not one of `allowed`.
 */
export function assertAllowedProgram(p: string, allowed: readonly string[]): void {
  const name = basename(p).toLowerCase();
  if (!allowed.includes(name)) {
    throw new Error(`Refusing to spawn "${p}": "${name}" is not an allowed program (${allowed.join(", ")})`);
  }
}

/**
 * Start a detached process and answer once the operating system has started
 * it. spawn() returns before that is known: for a program that is not there
 * the ChildProcess never gets a pid, and the reason comes in an error event
 * afterwards. A caller that reads child.pid right after spawn() so reports a
 * launch that did not happen. The promise rejects with that reason instead.
 */
export function spawnDetached(
  file: string,
  args: readonly string[],
  options: SpawnOptions,
): Promise<ChildProcess> {
  return new Promise((resolve, reject) => {
    const child = spawn(file, args, { ...options, detached: true });
    child.once("error", reject);
    child.once("spawn", () => {
      child.removeListener("error", reject);
      resolve(child);
    });
  });
}
