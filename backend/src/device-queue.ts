// Experimental storage primitive, not connected to the live mailbox or wire.
// The caller MUST authenticate the sender, authenticate each receiving device,
// check device enrollment/revocation, enforce rate limits and arrange expiry.
import { DELIVERY_WINDOW, KIND_MESSAGE, KIND_PREKEY_MESSAGE, MAX_BODY_BYTES, QUEUE_CAP, QUEUE_CAP_PER_SENDER, QUEUE_TTL_MS } from "./protocol";

/** Experimental bound on retry tombstones, including already acknowledged messages. */
export const DEVICE_DEDUP_CAP = 10_000;

export type EnqueueResult = "stored" | "duplicate" | "conflict" | "full" | "invalid" | "not_active";
export type DeviceDelivery = { seq: number; sender: string; senderDevice: string; kind: number; body: Uint8Array; token: string; at: number };

function isId(value: string, length: number): boolean {
  return value.length === length && /^[0-9a-f]+$/.test(value);
}
function hex(bytes: Uint8Array): string {
  return Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join("");
}

/** One instance per recipient account; never use without authenticated routing. */
export class DeviceQueue {
  constructor(private readonly storage: DurableObjectStorage) {
    const sql = storage.sql;
    sql.exec(`CREATE TABLE IF NOT EXISTS mdq_messages (
      seq INTEGER PRIMARY KEY AUTOINCREMENT, device_id TEXT NOT NULL, sender TEXT NOT NULL, sender_device TEXT NOT NULL,
      kind INTEGER NOT NULL, body BLOB NOT NULL, token TEXT NOT NULL, created INTEGER NOT NULL, expires INTEGER NOT NULL
    )`);
    sql.exec("CREATE INDEX IF NOT EXISTS mdq_device_seq ON mdq_messages(device_id, seq)");
    sql.exec(`CREATE TABLE IF NOT EXISTS mdq_dedup (
      device_id TEXT NOT NULL, sender TEXT NOT NULL, sender_device TEXT NOT NULL, message_id TEXT NOT NULL, digest TEXT NOT NULL,
      expires INTEGER NOT NULL, PRIMARY KEY (device_id, sender, sender_device, message_id)
    )`);
  }

  /** Removes expired ciphertext and retry tombstones. Caller must schedule this in production. */
  expire(): void {
    this.storage.transactionSync(() => {
      const now = Date.now();
      this.storage.sql.exec("DELETE FROM mdq_messages WHERE expires <= ?", now);
      this.storage.sql.exec("DELETE FROM mdq_dedup WHERE expires <= ?", now);
    });
  }

  /** One encrypted envelope and stable message ID per sender/target device. */
  async enqueue(deviceId: string, sender: string, senderDevice: string, messageId: string, kind: number, body: Uint8Array): Promise<EnqueueResult> {
    if (!isId(deviceId, 32) || !isId(sender, 64) || !isId(senderDevice, 32) || !isId(messageId, 32) ||
        (kind !== KIND_MESSAGE && kind !== KIND_PREKEY_MESSAGE) || body.length < 1 || body.length > MAX_BODY_BYTES) return "invalid";
    // Copy before hashing: no mutable input may change between verification and storage.
    const sealed = body.slice();
    const digestInput = new Uint8Array(sealed.length + 1);
    digestInput[0] = kind;
    digestInput.set(sealed, 1);
    const digest = hex(new Uint8Array(await crypto.subtle.digest("SHA-256", digestInput)));
    const sql = this.storage.sql;
    return this.storage.transactionSync(() => {
      const now = Date.now();
      if (!sql.exec("SELECT 1 FROM md_devices WHERE device_id = ? AND revoked_at IS NULL", deviceId).toArray().length) return "not_active";
      sql.exec("DELETE FROM mdq_messages WHERE expires <= ?", now);
      sql.exec("DELETE FROM mdq_dedup WHERE expires <= ?", now);
      const prior = sql.exec("SELECT digest FROM mdq_dedup WHERE device_id = ? AND sender = ? AND sender_device = ? AND message_id = ?", deviceId, sender, senderDevice, messageId).toArray()[0];
      if (prior) return prior.digest === digest ? "duplicate" : "conflict";
      if (Number(sql.exec("SELECT COUNT(*) AS n FROM mdq_messages").one().n) >= QUEUE_CAP ||
          Number(sql.exec("SELECT COUNT(*) AS n FROM mdq_messages WHERE sender = ?", sender).one().n) >= QUEUE_CAP_PER_SENDER ||
          Number(sql.exec("SELECT COUNT(*) AS n FROM mdq_dedup").one().n) >= DEVICE_DEDUP_CAP) return "full";
      const token = hex(crypto.getRandomValues(new Uint8Array(16)));
      sql.exec("INSERT INTO mdq_messages (device_id, sender, sender_device, kind, body, token, created, expires) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
        deviceId, sender, senderDevice, kind, sealed, token, now, now + QUEUE_TTL_MS);
      sql.exec("INSERT INTO mdq_dedup (device_id, sender, sender_device, message_id, digest, expires) VALUES (?, ?, ?, ?, ?, ?)",
        deviceId, sender, senderDevice, messageId, digest, now + QUEUE_TTL_MS);
      return "stored";
    });
  }

  /** Returns only this device's pending ciphertext; the caller must authenticate it. */
  pending(deviceId: string, after: number): DeviceDelivery[] {
    if (!isId(deviceId, 32) || !Number.isSafeInteger(after) || after < 0) return [];
    return this.storage.sql.exec(
      "SELECT seq, sender, sender_device, kind, body, token, created FROM mdq_messages WHERE device_id = ? AND seq > ? AND expires > ? AND EXISTS (SELECT 1 FROM md_devices WHERE md_devices.device_id = mdq_messages.device_id AND revoked_at IS NULL) ORDER BY seq LIMIT ?",
      deviceId, after, Date.now(), DELIVERY_WINDOW,
    ).toArray().map((row) => ({
      seq: row.seq as number, sender: row.sender as string, senderDevice: row.sender_device as string, kind: row.kind as number,
      body: new Uint8Array(row.body as ArrayBuffer), token: row.token as string, at: row.created as number,
    }));
  }

  /** A matching delivery token and device are required; caller must still authenticate the device. */
  acknowledge(deviceId: string, seq: number, token: string): boolean {
    if (!isId(deviceId, 32) || !isId(token, 32) || !Number.isSafeInteger(seq) || seq <= 0) return false;
    return this.storage.sql.exec(
      "DELETE FROM mdq_messages WHERE device_id = ? AND seq = ? AND token = ? AND expires > ? AND EXISTS (SELECT 1 FROM md_devices WHERE md_devices.device_id = mdq_messages.device_id AND revoked_at IS NULL) RETURNING seq",
      deviceId, seq, token, Date.now(),
    ).toArray().length === 1;
  }
}
