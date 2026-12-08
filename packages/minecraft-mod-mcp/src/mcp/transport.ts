import { McpServer } from "@modelcontextprotocol/sdk/server/mcp.js";
import { StdioServerTransport } from "@modelcontextprotocol/sdk/server/stdio.js";
import type { ModClient } from "../api/modClient.js";
import { registerHandlers } from "./handlers.js";
import { LAUNCHER } from "../mc/defaults.js";
import type { Readable } from "node:stream";

export function createMcpServer(mod: ModClient): McpServer {
  const mcpServer = new McpServer({
    name: LAUNCHER.mcpServerName,
    version: LAUNCHER.version,
  });

  registerHandlers(mcpServer, mod);

  return mcpServer;
}

export async function connectStdio(mcpServer: McpServer): Promise<void> {
  const transport = new StdioServerTransport();
  await mcpServer.connect(transport);
  endWithTheInput(process.stdin);
}

/**
 * The client closes our input when it goes away. Nothing would end this
 * process then: while no game is found, the search that runs in the
 * background keeps it alive for five minutes more. So it ends as soon as the
 * input ends. A game or a server that was launched from here is detached and
 * goes on.
 */
export function endWithTheInput(input: Readable, exit: (code: number) => void = (code) => process.exit(code)): void {
  // The input may have ended while the server was connecting; its event does not come again.
  if (input.readableEnded || input.destroyed) {
    exit(0);
    return;
  }
  const end = () => {
    input.off("end", end);
    input.off("close", end);
    exit(0);
  };
  input.once("end", end);
  input.once("close", end);
}
