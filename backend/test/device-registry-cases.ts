import { env, runInDurableObject } from "cloudflare:test";
import { describe, expect, it } from "vitest";
import { deviceAuthorizationTranscript, deviceRevocationTranscript, deviceLoginTranscript, type DeviceAuthorization } from "../src/device-authorization";
import { DeviceQueue } from "../src/device-queue";
import { DeviceRegistry, MAX_ENROLLMENT_CHALLENGES } from "../src/device-registry";
import { makeDevice, makeIdentity, randomBytes } from "./helpers";

async function makeRecord(account: Awaited<ReturnType<typeof makeIdentity>>, challenge: Uint8Array, deviceId = randomBytes(16)): Promise<DeviceAuthorization> {
  const identity = await makeIdentity();
  const auth = await makeDevice();
  const message = deviceAuthorizationTranscript(account.publicKey, deviceId, "web", identity.publicKey, auth.spki, challenge);
  return {
    deviceId, type: "web", identityKey: identity.publicKey, authKey: auth.spki,
    accountSignature: await account.sign(message), identitySignature: await identity.sign(message), authSignature: await auth.sign(message),
  };
}

describe("experimental device registry storage", () => {
  it("stores authorized devices and consumes each challenge exactly once", async () => {
    const account = await makeIdentity();
    const stub = env.MAILBOX.get(env.MAILBOX.idFromName(account.mailboxId));
    await runInDurableObject(stub, async (_, state) => {
      const registry = new DeviceRegistry(state.storage, account.publicKey);
      const challenge = registry.issueChallenge()!;
      const candidate = await makeRecord(account, challenge);
      expect(await registry.enroll(challenge, candidate, () => false)).toBe("not_allowed");
      expect(await registry.enroll(challenge, candidate)).toBe("registered");
      expect(await registry.enroll(challenge, candidate)).toBe("challenge_invalid");
      const rows = state.storage.sql.exec("SELECT device_id, type FROM md_devices").toArray();
      expect(rows).toHaveLength(1);
      expect(rows[0]!.type).toBe("web");
      expect(rows[0]!.device_id).toBe(Array.from(candidate.deviceId, (v) => v.toString(16).padStart(2, "0")).join(""));
    });
  });

  it("rejects forged proofs and expired or unknown challenges", async () => {
    const account = await makeIdentity();
    const stub = env.MAILBOX.get(env.MAILBOX.idFromName(account.mailboxId));
    await runInDurableObject(stub, async (_, state) => {
      const registry = new DeviceRegistry(state.storage, account.publicKey);
      const challenge = registry.issueChallenge()!;
      const candidate = await makeRecord(account, challenge);
      expect(await registry.enroll(challenge, { ...candidate, authSignature: new Uint8Array(0) })).toBe("bad_proof");
      state.storage.sql.exec("UPDATE md_enrollment_challenges SET expires = ?", Date.now() - 1);
      expect(await registry.enroll(challenge, candidate)).toBe("challenge_invalid");
      const unknown = randomBytes(32);
      expect(await registry.enroll(unknown, await makeRecord(account, unknown))).toBe("challenge_invalid");
      expect(state.storage.sql.exec("SELECT 1 FROM md_devices").toArray()).toHaveLength(0);
    });
  });

  it("allows only one concurrent enrollment for a challenge", async () => {
    const account = await makeIdentity();
    const stub = env.MAILBOX.get(env.MAILBOX.idFromName(account.mailboxId));
    await runInDurableObject(stub, async (_, state) => {
      const registry = new DeviceRegistry(state.storage, account.publicKey);
      const challenge = registry.issueChallenge()!;
      const first = await makeRecord(account, challenge);
      const second = await makeRecord(account, challenge);
      const results = await Promise.all([registry.enroll(challenge, first), registry.enroll(challenge, second)]);
      expect(results.sort()).toEqual(["challenge_invalid", "registered"]);
      expect(state.storage.sql.exec("SELECT 1 FROM md_devices").toArray()).toHaveLength(1);
    });
  });

  it("rejects duplicate ids without overwriting and enforces the device cap", async () => {
    const account = await makeIdentity();
    const stub = env.MAILBOX.get(env.MAILBOX.idFromName(account.mailboxId));
    await runInDurableObject(stub, async (_, state) => {
      const registry = new DeviceRegistry(state.storage, account.publicKey);
      const firstChallenge = registry.issueChallenge()!;
      const first = await makeRecord(account, firstChallenge);
      expect(await registry.enroll(firstChallenge, first)).toBe("registered");
      const nextChallenge = registry.issueChallenge()!;
      const duplicate = await makeRecord(account, nextChallenge, first.deviceId);
      expect(await registry.enroll(nextChallenge, duplicate)).toBe("device_exists");
      for (let i = 0; i < 63; i++) {
        state.storage.sql.exec(`INSERT INTO md_devices
          (device_id, type, identity_key, auth_key, challenge, account_signature, identity_signature, auth_signature, created_at)
          VALUES (?, 'web', x'00', x'00', x'00', x'00', x'00', x'00', 1)`, `filler-${i}`);
      }
      expect(await registry.enroll(nextChallenge, await makeRecord(account, nextChallenge))).toBe("full");
      expect(Number(state.storage.sql.exec("SELECT COUNT(*) AS n FROM md_devices").one().n)).toBe(64);
    });
  });

  it("revokes with an account signature, consumes the challenge, and clears only that device", async () => {
    const account = await makeIdentity();
    const stranger = await makeIdentity();
    const stub = env.MAILBOX.get(env.MAILBOX.idFromName(account.mailboxId));
    await runInDurableObject(stub, async (_, state) => {
      const registry = new DeviceRegistry(state.storage, account.publicKey);
      const queue = new DeviceQueue(state.storage);
      const firstChallenge = registry.issueChallenge()!;
      const first = await makeRecord(account, firstChallenge);
      expect(await registry.enroll(firstChallenge, first)).toBe("registered");
      const secondChallenge = registry.issueChallenge()!;
      const second = await makeRecord(account, secondChallenge);
      expect(await registry.enroll(secondChallenge, second)).toBe("registered");
      const hex = (bytes: Uint8Array) => Array.from(bytes, (v) => v.toString(16).padStart(2, "0")).join("");
      const firstId = hex(first.deviceId);
      const secondId = hex(second.deviceId);
      const sender = "a".repeat(64);
      const senderDevice = "b".repeat(32);
      const msgId = "c".repeat(32);
      expect(await queue.enqueue(firstId, sender, senderDevice, msgId, 2, new Uint8Array([1]))).toBe("stored");
      expect(await queue.enqueue(secondId, sender, senderDevice, msgId, 2, new Uint8Array([1]))).toBe("stored");
      const pending = queue.pending(firstId, 0)[0]!;
      const nonce = registry.issueChallenge()!;
      const transcript = deviceRevocationTranscript(account.publicKey, first.deviceId, nonce);
      expect(await registry.revoke(nonce, first.deviceId, await stranger.sign(transcript))).toBe("bad_proof");
      const signature = await account.sign(transcript);
      const [revoked, send] = await Promise.all([
        registry.revoke(nonce, first.deviceId, signature),
        queue.enqueue(firstId, sender, senderDevice, "d".repeat(32), 2, new Uint8Array([2])),
      ]);
      expect(revoked).toBe("revoked");
      expect(["stored", "not_active"]).toContain(send);
      expect(queue.pending(firstId, 0)).toHaveLength(0);
      expect(queue.acknowledge(firstId, pending.seq, pending.token)).toBe(false);
      expect(await queue.enqueue(firstId, sender, senderDevice, "e".repeat(32), 2, new Uint8Array([3]))).toBe("not_active");
      expect(queue.pending(secondId, 0)).toHaveLength(1);
      expect(await registry.revoke(nonce, first.deviceId, signature)).toBe("challenge_invalid");
      const replacementChallenge = registry.issueChallenge()!;
      expect(await registry.enroll(replacementChallenge, await makeRecord(account, replacementChallenge, first.deviceId))).toBe("device_exists");
      expect(state.storage.sql.exec("SELECT 1 FROM mdq_messages WHERE device_id = ?", firstId).toArray()).toHaveLength(0);
      expect(state.storage.sql.exec("SELECT 1 FROM mdq_dedup WHERE device_id = ?", firstId).toArray()).toHaveLength(0);
      const revokedRow = state.storage.sql.exec("SELECT revoked_at, revoke_signature FROM md_devices WHERE device_id = ?", firstId).one();
      expect(revokedRow.revoked_at).not.toBeNull();
      expect(new Uint8Array(revokedRow.revoke_signature as ArrayBuffer)).toEqual(signature);
    });
  });

  it("authenticates only the enrolled device key and rejects a revoked device", async () => {
    const account = await makeIdentity();
    const identity = await makeIdentity();
    const auth = await makeDevice();
    const stranger = await makeDevice();
    const stub = env.MAILBOX.get(env.MAILBOX.idFromName(account.mailboxId));
    await runInDurableObject(stub, async (_, state) => {
      const registry = new DeviceRegistry(state.storage, account.publicKey);
      const device = randomBytes(16);
      const nonce = registry.issueChallenge()!;
      const enrollment = deviceAuthorizationTranscript(account.publicKey, device, "phone", identity.publicKey, auth.spki, nonce);
      expect(await registry.enroll(nonce, {
        deviceId: device, type: "phone", identityKey: identity.publicKey, authKey: auth.spki,
        accountSignature: await account.sign(enrollment), identitySignature: await identity.sign(enrollment), authSignature: await auth.sign(enrollment),
      })).toBe("registered");
      const loginNonce = randomBytes(32);
      const login = deviceLoginTranscript(account.publicKey, device, loginNonce);
      const signature = await auth.sign(login);
      expect(await registry.authenticate(device, loginNonce, signature)).toBe(true);
      expect(await registry.authenticate(device, loginNonce, await stranger.sign(login))).toBe(false);
      expect(await registry.authenticate(device, randomBytes(32), signature)).toBe(false);
      expect(await registry.authenticate(randomBytes(16), loginNonce, signature)).toBe(false);
      const revokeNonce = registry.issueChallenge()!;
      const revoke = deviceRevocationTranscript(account.publicKey, device, revokeNonce);
      expect(await registry.revoke(revokeNonce, device, await account.sign(revoke))).toBe("revoked");
      expect(await registry.authenticate(device, loginNonce, signature)).toBe(false);
    });
  });

  it("bounds pending challenges and binds a registry to one account", async () => {
    const account = await makeIdentity();
    const stranger = await makeIdentity();
    const stub = env.MAILBOX.get(env.MAILBOX.idFromName(account.mailboxId));
    await runInDurableObject(stub, (_, state) => {
      const registry = new DeviceRegistry(state.storage, account.publicKey);
      for (let i = 0; i < MAX_ENROLLMENT_CHALLENGES; i++) expect(registry.issueChallenge()).not.toBeNull();
      expect(registry.issueChallenge()).toBeNull();
      state.storage.sql.exec("UPDATE md_enrollment_challenges SET expires = ?", Date.now() - 1);
      expect(registry.issueChallenge()).not.toBeNull();
      expect(() => new DeviceRegistry(state.storage, stranger.publicKey)).toThrow();
    });
  });
});
