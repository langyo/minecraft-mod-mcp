import { createHash } from "node:crypto";
import { AUTH } from "./defaults.js";
import { assertSafeUrl } from "./urlGuard.js";

export interface DeviceCodeInfo {
  user_code: string;
  device_code: string;
  verification_uri: string;
  interval: number;
  expires_in: number;
  message: string;
}

export interface MicrosoftProfile {
  uuid: string;
  username: string;
  access_token: string;
  refresh_token: string;
  expires_at: number;
}

export async function startDeviceAuth(): Promise<DeviceCodeInfo> {
  const resp = await fetch(AUTH.deviceCodeUrl, {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      client_id: AUTH.microsoftClientId,
      scope: AUTH.oauthScope,
    }),
  });

  if (!resp.ok) {
    const body = await resp.text();
    throw new Error(`Device code request failed (${resp.status}): ${body}`);
  }

  return resp.json() as Promise<DeviceCodeInfo>;
}

export async function pollDeviceAuth(deviceCode: string): Promise<MicrosoftProfile> {
  const oauthTokens = await pollForTokens(deviceCode);

  const accessToken = oauthTokens.access_token as string;
  const refreshToken = oauthTokens.refresh_token as string;
  const expiresIn = (oauthTokens.expires_in as number) || AUTH.defaultExpiresIn;
  const expiresAt = nowTimestamp() + expiresIn;

  return authChain(accessToken, refreshToken, expiresAt);
}

export async function refreshToken(refreshToken: string): Promise<MicrosoftProfile> {
  const resp = await fetch(AUTH.tokenUrl, {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "refresh_token",
      client_id: AUTH.microsoftClientId,
      refresh_token: refreshToken,
      scope: AUTH.oauthScope,
    }),
  });

  if (!resp.ok) {
    const body = await resp.text();
    throw new Error(`Token refresh failed (${resp.status}): ${body}`);
  }

  const body = (await resp.json()) as Record<string, unknown>;
  const accessToken = body.access_token as string;
  const newRefreshToken = body.refresh_token as string;
  const expiresIn = (body.expires_in as number) || AUTH.defaultExpiresIn;
  const expiresAt = nowTimestamp() + expiresIn;

  return authChain(accessToken, newRefreshToken, expiresAt);
}

async function pollForTokens(deviceCode: string): Promise<Record<string, unknown>> {
  while (true) {
    const resp = await fetch(AUTH.tokenUrl, {
      method: "POST",
      headers: { "Content-Type": "application/x-www-form-urlencoded" },
      body: new URLSearchParams({
        grant_type: "urn:ietf:params:oauth:grant-type:device_code",
        client_id: AUTH.microsoftClientId,
        device_code: deviceCode,
      }),
    });

    const body = (await resp.json()) as Record<string, unknown>;

    const error = body.error as string | undefined;
    if (error) {
      switch (error) {
        case "authorization_pending":
          await sleep(AUTH.pollIntervalMs);
          continue;
        case "slow_down":
          await sleep(AUTH.slowDownIntervalMs);
          continue;
        case "expired_token":
          throw new Error("Device code expired. Please try again.");
        case "cancelled":
          throw new Error("Authentication was cancelled.");
        default:
          throw new Error(`OAuth error: ${error} - ${body.error_description ?? "Unknown"}`);
      }
    }

    return body;
  }
}

async function authChain(
  liveAccessToken: string,
  refreshToken: string,
  expiresAt: number,
): Promise<MicrosoftProfile> {
  const [uhs, xstsToken] = await xboxAuth(liveAccessToken);
  const mcToken = await minecraftLogin(uhs, xstsToken);
  const [uuid, username] = await minecraftProfile(mcToken);

  return { uuid, username, access_token: mcToken, refresh_token: refreshToken, expires_at: expiresAt };
}

async function xboxAuth(liveAccessToken: string): Promise<[string, string]> {
  const xblResp = await postJson(AUTH.xblAuthUrl, {
    Properties: {
      AuthMethod: "RPS",
      SiteName: AUTH.xblSiteName,
      RpsTicket: `d=${liveAccessToken}`,
    },
    RelyingParty: AUTH.xblRelyingParty,
    TokenType: "JWT",
  });

  const xblToken = xblResp.Token as string;
  const displayClaims = xblResp.DisplayClaims as Record<string, Array<Record<string, string>>>;
  const uhsValue = displayClaims.xui[0].uhs;

  const xstsResp = await postJson(AUTH.xstsAuthUrl, {
    Properties: { SandboxId: AUTH.xstsSandboxId, UserTokens: [xblToken] },
    RelyingParty: AUTH.xstsRelyingParty,
    TokenType: "JWT",
  });

  const xstsToken = xstsResp.Token as string;
  return [uhsValue, xstsToken];
}

async function minecraftLogin(uhs: string, xstsToken: string): Promise<string> {
  const resp = await postJson(AUTH.mcLoginUrl, {
    identityToken: `XBL3.0 x=${uhs};${xstsToken}`,
  });
  return resp.access_token as string;
}

async function minecraftProfile(mcAccessToken: string): Promise<[string, string]> {
  const resp = await fetch(AUTH.mcProfileUrl, {
    headers: { Authorization: `Bearer ${mcAccessToken}` },
  });
  const body = (await resp.json()) as Record<string, unknown>;
  return [body.id as string, body.name as string];
}

async function postJson(url: string, body: unknown): Promise<Record<string, unknown>> {
  const resp = await fetch(assertSafeUrl(url), {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(body),
  });
  return (await resp.json()) as Record<string, unknown>;
}

function nowTimestamp(): number {
  return Math.floor(Date.now() / 1000);
}

function sleep(ms: number): Promise<void> {
  return new Promise((r) => setTimeout(r, ms));
}

/**
 * The UUID a game gives an offline player: the version 3 UUID of
 * "OfflinePlayer:" and the name, which every launcher derives the same way.
 * It does not depend on the clock, so the same name is the same player again.
 */
export function createOfflineUuid(username: string): string {
  const digest = createHash("md5").update(`OfflinePlayer:${username}`, "utf8").digest();
  digest[6] = (digest[6]! & 0x0f) | 0x30;
  digest[8] = (digest[8]! & 0x3f) | 0x80;
  const hex = digest.toString("hex");
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`;
}
