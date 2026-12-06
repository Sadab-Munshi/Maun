import { describe, expect, it } from "vitest";
import { deviceAuthorizationTranscript as transcript, deviceRevocationTranscript, deviceLoginTranscript, type DeviceType } from "../src/device-authorization";

const account = new Uint8Array(32).fill(1);
const device = new Uint8Array(16).fill(2);
const identity = new Uint8Array(32).fill(3);
const auth = new Uint8Array(91).fill(4);
const challenge = new Uint8Array(32).fill(5);

async function hexDigest(bytes: Uint8Array): Promise<string> {
  const digest = new Uint8Array(await crypto.subtle.digest("SHA-256", bytes));
  return [...digest].map((b) => b.toString(16).padStart(2, "0")).join("");
}

describe("device authorization transcript", () => {
  it("matches the Android test vector", async () => {
    const bytes = transcript(account, device, "web", identity, auth, challenge);
    expect(bytes.length).toBe(229);
    expect(await hexDigest(bytes)).toBe("dda15c3ca7a6ae7d2887a012af902761f70314411ca7244ad9d8bc39e4acd3cb");
  });

  it("matches the Android login vector", async () => {
    expect(await hexDigest(deviceLoginTranscript(account, device, challenge))).toBe(
      "1667b94017876bbfd989f4e5bad499e92a1c33205a15c956063ac42d0ce06dcf",
    );
    expect(() => deviceLoginTranscript(account, new Uint8Array(15), challenge)).toThrow();
  });

  it("matches the Android revocation vector", async () => {
    expect(await hexDigest(deviceRevocationTranscript(account, device, challenge))).toBe(
      "50b4a7c08afbd96d9d2764ed20f24d238f23566428843613491a99b15111663e",
    );
    expect(() => deviceRevocationTranscript(account, new Uint8Array(15), challenge)).toThrow();
  });

  it("binds every field and separates device types", () => {
    const original = transcript(account, device, "web", identity, auth, challenge);
    const changed = (input: Uint8Array) => { const copy = input.slice(); copy[0] = copy[0]! ^ 1; return copy; };
    const variants = [
      transcript(changed(account), device, "web", identity, auth, challenge),
      transcript(account, changed(device), "web", identity, auth, challenge),
      transcript(account, device, "phone", identity, auth, challenge),
      transcript(account, device, "desktop", identity, auth, challenge),
      transcript(account, device, "bot", identity, auth, challenge),
      transcript(account, device, "web", changed(identity), auth, challenge),
      transcript(account, device, "web", identity, changed(auth), challenge),
      transcript(account, device, "web", identity, auth, changed(challenge)),
    ];
    for (const variant of variants) expect(variant).not.toEqual(original);
  });

  it("rejects invalid lengths and unrecognized types", () => {
    expect(() => transcript(new Uint8Array(31), device, "web", identity, auth, challenge)).toThrow();
    expect(() => transcript(account, new Uint8Array(15), "web", identity, auth, challenge)).toThrow();
    expect(() => transcript(account, device, "web", new Uint8Array(31), auth, challenge)).toThrow();
    expect(() => transcript(account, device, "web", identity, new Uint8Array(90), challenge)).toThrow();
    expect(() => transcript(account, device, "web", identity, auth, new Uint8Array(31))).toThrow();
    expect(() => transcript(account, device, "toString" as DeviceType, identity, auth, challenge)).toThrow();
  });
});
