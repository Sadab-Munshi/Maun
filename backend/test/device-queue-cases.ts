import { env, runInDurableObject } from "cloudflare:test";
import { describe, expect, it } from "vitest";
import { DeviceQueue, DEVICE_DEDUP_CAP } from "../src/device-queue";
import { DeviceRegistry } from "../src/device-registry";
import { DELIVERY_WINDOW, MAX_BODY_BYTES, QUEUE_CAP_PER_SENDER } from "../src/protocol";
import { makeIdentity, randomBytes } from "./helpers";

const deviceA = "a".repeat(32);
const deviceB = "b".repeat(32);
const sender = "c".repeat(64);
const senderDevice = "d".repeat(32);
const id = (n: number) => n.toString(16).padStart(32, "0");

async function inQueue(fn: (queue: DeviceQueue, storage: DurableObjectStorage) => Promise<void>) {
  const owner = await makeIdentity();
  const stub = env.MAILBOX.get(env.MAILBOX.idFromName(owner.mailboxId));
  await runInDurableObject(stub, async (_, state) => {
    new DeviceRegistry(state.storage, owner.publicKey);
    for (const device of [deviceA, deviceB]) {
      state.storage.sql.exec(`INSERT INTO md_devices
        (device_id, type, identity_key, auth_key, challenge, account_signature, identity_signature, auth_signature, created_at)
        VALUES (?, 'web', x'00', x'00', x'00', x'00', x'00', x'00', 1)`, device);
    }
    await fn(new DeviceQueue(state.storage), state.storage);
  });
}

describe("experimental per-device queue", () => {
  it("isolates deliveries and requires the matching device and token to acknowledge", async () => {
    await inQueue(async (queue) => {
      const body = randomBytes(25);
      expect(await queue.enqueue(deviceA, sender, senderDevice, id(1), 3, body)).toBe("stored");
      expect(await queue.enqueue(deviceB, sender, senderDevice, id(1), 3, body)).toBe("stored");
      const [a] = queue.pending(deviceA, 0);
      const [b] = queue.pending(deviceB, 0);
      expect(a!.body).toEqual(body);
      expect(a!.senderDevice).toBe(senderDevice);
      expect(b!.body).toEqual(body);
      expect(queue.acknowledge(deviceB, a!.seq, a!.token)).toBe(false);
      expect(queue.acknowledge(deviceA, a!.seq, b!.token)).toBe(false);
      expect(queue.acknowledge(deviceA, a!.seq, a!.token)).toBe(true);
      expect(queue.acknowledge(deviceA, a!.seq, a!.token)).toBe(false);
      expect(queue.pending(deviceA, 0)).toHaveLength(0);
      expect(queue.pending(deviceB, 0)).toHaveLength(1);
    });
  });

  it("deduplicates retries before and after acknowledgement and rejects conflicts", async () => {
    await inQueue(async (queue) => {
      const body = randomBytes(20);
      expect(await queue.enqueue(deviceA, sender, senderDevice, id(2), 2, body)).toBe("stored");
      expect(await queue.enqueue(deviceA, sender, senderDevice, id(2), 2, body)).toBe("duplicate");
      expect(await queue.enqueue(deviceA, sender, senderDevice, id(2), 3, body)).toBe("conflict");
      expect(await queue.enqueue(deviceA, sender, senderDevice, id(2), 2, randomBytes(20))).toBe("conflict");
      const otherSenderDevice = "e".repeat(32);
      expect(await queue.enqueue(deviceA, sender, otherSenderDevice, id(2), 2, body)).toBe("stored");
      const second = queue.pending(deviceA, 0).find((item) => item.senderDevice === otherSenderDevice)!;
      expect(queue.acknowledge(deviceA, second.seq, second.token)).toBe(true);
      const row = queue.pending(deviceA, 0)[0]!;
      expect(queue.acknowledge(deviceA, row.seq, row.token)).toBe(true);
      expect(await queue.enqueue(deviceA, sender, senderDevice, id(2), 2, body)).toBe("duplicate");
      expect(queue.pending(deviceA, 0)).toHaveLength(0);
    });
  });

  it("rejects invalid inputs and bounds each delivery window", async () => {
    await inQueue(async (queue) => {
      expect(await queue.enqueue("bad", sender, senderDevice, id(1), 2, randomBytes(1))).toBe("invalid");
      expect(await queue.enqueue(deviceA, sender, senderDevice, id(1), 4, randomBytes(1))).toBe("invalid");
      expect(await queue.enqueue(deviceA, sender, senderDevice, id(1), 2, new Uint8Array(0))).toBe("invalid");
      expect(await queue.enqueue(deviceA, sender, senderDevice, id(1), 2, new Uint8Array(MAX_BODY_BYTES + 1))).toBe("invalid");
      for (let i = 0; i < DELIVERY_WINDOW + 1; i++) expect(await queue.enqueue(deviceA, sender, senderDevice, id(i), 2, randomBytes(1))).toBe("stored");
      const first = queue.pending(deviceA, 0);
      expect(first).toHaveLength(DELIVERY_WINDOW);
      expect(queue.pending(deviceA, first[first.length - 1]!.seq)).toHaveLength(1);
      expect(queue.pending(deviceA, -1)).toHaveLength(0);
    });
  });

  it("bounds queued messages and deduplication records", async () => {
    await inQueue(async (queue, storage) => {
      for (let i = 0; i < QUEUE_CAP_PER_SENDER; i++) expect(await queue.enqueue(deviceA, sender, senderDevice, id(i), 2, new Uint8Array([1]))).toBe("stored");
      expect(await queue.enqueue(deviceA, sender, senderDevice, id(QUEUE_CAP_PER_SENDER), 2, new Uint8Array([1]))).toBe("full");
      storage.sql.exec("DELETE FROM mdq_messages");
      for (let i = QUEUE_CAP_PER_SENDER; i < DEVICE_DEDUP_CAP; i++) {
        storage.sql.exec("INSERT INTO mdq_dedup VALUES (?, ?, ?, ?, ?, ?)", deviceA, sender, senderDevice, id(i), "hash", Date.now() + 60000);
      }
      expect(await queue.enqueue(deviceA, sender, senderDevice, id(DEVICE_DEDUP_CAP), 2, new Uint8Array([1]))).toBe("full");
    });
  });

  it("expires ciphertext and retry records", async () => {
    await inQueue(async (queue, storage) => {
      const body = randomBytes(3);
      expect(await queue.enqueue(deviceA, sender, senderDevice, id(3), 2, body)).toBe("stored");
      storage.sql.exec("UPDATE mdq_messages SET expires = ?", Date.now() - 1);
      storage.sql.exec("UPDATE mdq_dedup SET expires = ?", Date.now() - 1);
      expect(queue.pending(deviceA, 0)).toHaveLength(0);
      queue.expire();
      expect(storage.sql.exec("SELECT 1 FROM mdq_messages").toArray()).toHaveLength(0);
      expect(storage.sql.exec("SELECT 1 FROM mdq_dedup").toArray()).toHaveLength(0);
      expect(await queue.enqueue(deviceA, sender, senderDevice, id(3), 2, body)).toBe("stored");
    });
  });
});
