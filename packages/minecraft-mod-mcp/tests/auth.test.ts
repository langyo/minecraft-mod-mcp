import { describe, expect, it } from "vitest";
import { createOfflineUuid } from "../src/mc/auth.js";
import { launchUuid } from "../src/mc/settings.js";

const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-3[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/;

describe("createOfflineUuid", () => {
  it("is the offline UUID a game derives from the name", () => {
    expect(createOfflineUuid("Notch")).toBe("b50ad385-829d-3141-a216-7e7d7539ba7f");
  });

  it("is the same for the same name and has the UUID layout", () => {
    const a = createOfflineUuid("langyo");
    expect(a).toMatch(UUID_RE);
    expect(createOfflineUuid("langyo")).toBe(a);
    expect(createOfflineUuid("langyo2")).not.toBe(a);
  });
});

describe("launchUuid", () => {
  it("gives an offline account the offline UUID of its name, not what an older bridge stored", () => {
    // 37 characters: an older bridge stored this for the account, and a
    // 1.20.4 game refused to start on it ("UUID string too large").
    expect(launchUuid({ type: "offline", uuid: "bdd5dd84-bdd5-9d84-df8e--1da480b8a2cc", username: "langyo" }))
      .toBe("a4870f0f-bf6e-3674-a66a-584bf736bd4e");
  });

  it("keeps the stored UUID of a Microsoft account", () => {
    expect(launchUuid({ type: "microsoft", uuid: "069a79f4-44e9-4726-a5be-fca90e38aaf5", username: "Notch",
      access_token: "test-access", refresh_token: "test-refresh", not_after: 1 }))
      .toBe("069a79f4-44e9-4726-a5be-fca90e38aaf5");
  });
});
