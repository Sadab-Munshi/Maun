import { env, runInDurableObject } from "cloudflare:test";
import { describe, expect, it } from "vitest";
import { deviceAuthorizationTranscript, deviceRevocationTranscript } from "../src/device-authorization";
import { DeviceRegistry } from "../src/device-registry";
import { DevicePrekeys, MAX_DEVICE_PREKEY_IDS } from "../src/device-prekeys";
import { EC_KEY_BYTES, KYBER_KEY_BYTES, MAX_ONE_TIME_KEYS, MAX_ONE_TIME_KEYS_PER_FRAME } from "../src/protocol";
import { makeDevice, makeIdentity, randomBytes } from "./helpers";

const hex = (bytes: Uint8Array) => Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join("");

describe("experimental device prekeys", () => {
  it("isolates signed bundles, consumes one-time keys once, and clears them on revocation", async () => {
    const account = await makeIdentity();
    const identity = await makeIdentity();
    const otherIdentity = await makeIdentity();
    const auth = await makeDevice();
    const stub = env.MAILBOX.get(env.MAILBOX.idFromName(account.mailboxId));
    await runInDurableObject(stub, async (_, state) => {
      const registry = new DeviceRegistry(state.storage, account.publicKey);
      const prekeys = new DevicePrekeys(state.storage);
      const ids = [randomBytes(16), randomBytes(16)];
      for (const [i, deviceIdentity] of [identity, otherIdentity].entries()) {
        const nonce = registry.issueChallenge()!;
        const transcript = deviceAuthorizationTranscript(account.publicKey, ids[i]!, "phone", deviceIdentity.publicKey, auth.spki, nonce);
        expect(await registry.enroll(nonce, {
          deviceId: ids[i]!, type: "phone", identityKey: deviceIdentity.publicKey, authKey: auth.spki,
          accountSignature: await account.sign(transcript), identitySignature: await deviceIdentity.sign(transcript), authSignature: await auth.sign(transcript),
        })).toBe("registered");
      }
      const first = hex(ids[0]!);
      const second = hex(ids[1]!);
      const spkData = randomBytes(EC_KEY_BYTES);
      const kpkData = randomBytes(KYBER_KEY_BYTES);
      const spk = { id: 1, key: spkData, sig: await identity.sign(spkData) };
      const kpk = { id: 1, key: kpkData, sig: await identity.sign(kpkData) };
      expect(await prekeys.publish(first, 1, spk, kpk)).toBe("saved");
      expect(await prekeys.publish(second, 1, spk, kpk)).toBe("bad_signature");
      expect(prekeys.take(second)).toBe("no_keys");
      expect(await prekeys.publish(first, 0, spk, kpk)).toBe("invalid");
      const oneTime = [{ id: 1, key: randomBytes(EC_KEY_BYTES) }, { id: 2, key: randomBytes(EC_KEY_BYTES) }];
      expect(prekeys.publishOneTime(first, oneTime)).toBe("saved");
      const a = prekeys.take(first);
      const b = prekeys.take(first);
      const c = prekeys.take(first);
      expect(typeof a).toBe("object");
      if (typeof a !== "string" && typeof b !== "string" && typeof c !== "string") {
        expect(a.otk).toEqual(oneTime[0]);
        expect(b.otk).toEqual(oneTime[1]);
        expect(c.otk).toBeNull();
        expect(a.spk).toEqual(spk);
        expect(prekeys.publishOneTime(first, oneTime)).toBe("saved");
        const retry = prekeys.take(first);
        expect(typeof retry === "string" ? retry : retry.otk).toBeNull();
      } else throw new Error("expected bundles");
      expect(prekeys.publishOneTime(first, [{ id: 3, key: randomBytes(EC_KEY_BYTES) }])).toBe("saved");
      const nonce = registry.issueChallenge()!;
      const message = deviceRevocationTranscript(account.publicKey, ids[0]!, nonce);
      expect(await registry.revoke(nonce, ids[0]!, await account.sign(message))).toBe("revoked");
      expect(prekeys.take(first)).toBe("not_active");
      expect(prekeys.publishOneTime(first, oneTime)).toBe("not_active");
      expect(await prekeys.publish(first, 1, spk, kpk)).toBe("not_active");
      expect(state.storage.sql.exec("SELECT 1 FROM md_prekeys WHERE device_id = ?", first).toArray()).toHaveLength(0);
      expect(state.storage.sql.exec("SELECT 1 FROM md_otks WHERE device_id = ?", first).toArray()).toHaveLength(0);
      expect(state.storage.sql.exec("SELECT 1 FROM md_otk_ids WHERE device_id = ?", first).toArray()).toHaveLength(0);
    });
  });

  it("bounds batches and retained one-time keys per device", async () => {
    const account = await makeIdentity();
    const stub = env.MAILBOX.get(env.MAILBOX.idFromName(account.mailboxId));
    await runInDurableObject(stub, (_, state) => {
      new DeviceRegistry(state.storage, account.publicKey);
      const prekeys = new DevicePrekeys(state.storage);
      const id = "a".repeat(32);
      state.storage.sql.exec(`INSERT INTO md_devices
        (device_id, type, identity_key, auth_key, challenge, account_signature, identity_signature, auth_signature, created_at)
        VALUES (?, 'web', x'00', x'00', x'00', x'00', x'00', x'00', 1)`, id);
      const batch = (start: number, count: number) => Array.from({ length: count }, (_, i) => ({ id: start + i, key: randomBytes(EC_KEY_BYTES) }));
      expect(prekeys.publishOneTime(id, [])).toBe("invalid");
      expect(prekeys.publishOneTime(id, batch(1, MAX_ONE_TIME_KEYS_PER_FRAME + 1))).toBe("invalid");
      expect(prekeys.publishOneTime(id, batch(1, 50))).toBe("saved");
      expect(prekeys.publishOneTime(id, batch(1, 50))).toBe("saved");
      expect(prekeys.publishOneTime(id, batch(51, 50))).toBe("saved");
      expect(prekeys.publishOneTime(id, batch(101, 1))).toBe("saved");
      expect(Number(state.storage.sql.exec("SELECT COUNT(*) AS n FROM md_otks WHERE device_id = ?", id).one().n)).toBe(MAX_ONE_TIME_KEYS);
      state.storage.sql.exec("DELETE FROM md_otks WHERE device_id = ?", id);
      for (let n = MAX_ONE_TIME_KEYS + 1; n <= MAX_DEVICE_PREKEY_IDS; n++) {
        state.storage.sql.exec("INSERT INTO md_otk_ids (device_id, key_id) VALUES (?, ?)", id, n);
      }
      expect(prekeys.publishOneTime(id, batch(MAX_DEVICE_PREKEY_IDS + 1, 1))).toBe("full");
      expect(state.storage.sql.exec("SELECT 1 FROM md_otks WHERE device_id = ?", id).toArray()).toHaveLength(0);
    });
  });
});
