import { describe, expect, it } from "vitest";
import { deviceAuthorizationTranscript, verifyDeviceAuthorization, type DeviceAuthorization } from "../src/device-authorization";
import { makeDevice, makeIdentity, randomBytes } from "./helpers";

async function signedCandidate() {
  const account = await makeIdentity();
  const identity = await makeIdentity();
  const auth = await makeDevice();
  const challenge = randomBytes(32);
  const deviceId = randomBytes(16);
  const transcript = deviceAuthorizationTranscript(account.publicKey, deviceId, "web", identity.publicKey, auth.spki, challenge);
  const candidate: DeviceAuthorization = {
    deviceId, type: "web", identityKey: identity.publicKey, authKey: auth.spki,
    accountSignature: await account.sign(transcript),
    identitySignature: await identity.sign(transcript),
    authSignature: await auth.sign(transcript),
  };
  return { account, identity, auth, challenge, candidate };
}

function flip(bytes: Uint8Array): Uint8Array {
  const result = bytes.slice();
  result[0] = result[0]! ^ 1;
  return result;
}

describe("experimental device authorization proofs", () => {
  it("accepts authorization from the account and proof from both device keys", async () => {
    const { account, challenge, candidate } = await signedCandidate();
    expect(await verifyDeviceAuthorization(account.publicKey, challenge, candidate)).toBe(true);
  });

  it("rejects changed server context and every changed candidate field", async () => {
    const { account, challenge, candidate } = await signedCandidate();
    expect(await verifyDeviceAuthorization(flip(account.publicKey), challenge, candidate)).toBe(false);
    expect(await verifyDeviceAuthorization(account.publicKey, flip(challenge), candidate)).toBe(false);
    const variants: DeviceAuthorization[] = [
      { ...candidate, deviceId: flip(candidate.deviceId) },
      { ...candidate, type: "phone" },
      { ...candidate, identityKey: flip(candidate.identityKey) },
      { ...candidate, authKey: flip(candidate.authKey) },
      { ...candidate, accountSignature: flip(candidate.accountSignature) },
      { ...candidate, identitySignature: flip(candidate.identitySignature) },
      { ...candidate, authSignature: flip(candidate.authSignature) },
    ];
    for (const variant of variants) expect(await verifyDeviceAuthorization(account.publicKey, challenge, variant)).toBe(false);
  });

  it("requires signatures from all three bound keys", async () => {
    const { account, challenge, candidate } = await signedCandidate();
    const outsider = await makeIdentity();
    const otherDevice = await makeDevice();
    const transcript = deviceAuthorizationTranscript(account.publicKey, candidate.deviceId, candidate.type, candidate.identityKey, candidate.authKey, challenge);
    const variants: DeviceAuthorization[] = [
      { ...candidate, accountSignature: await outsider.sign(transcript) },
      { ...candidate, identitySignature: await outsider.sign(transcript) },
      { ...candidate, authSignature: await otherDevice.sign(transcript) },
      { ...candidate, authSignature: new Uint8Array(0) },
    ];
    for (const variant of variants) expect(await verifyDeviceAuthorization(account.publicKey, challenge, variant)).toBe(false);
  });

  it("rejects malformed transcript fields", async () => {
    const { account, challenge, candidate } = await signedCandidate();
    expect(await verifyDeviceAuthorization(account.publicKey, challenge, { ...candidate, deviceId: new Uint8Array(15) })).toBe(false);
    expect(await verifyDeviceAuthorization(account.publicKey, new Uint8Array(31), candidate)).toBe(false);
  });
});
