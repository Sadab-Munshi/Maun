// Experimental, internal device-enrollment storage. Not wired to a route or
// to an existing mailbox. Before use, the caller must authenticate the account
// and authorize challenge issuance. This is not a complete device registry.
import {
  ACCOUNT_KEY_BYTES,
  DEVICE_CHALLENGE_BYTES,
  DEVICE_ID_BYTES,
  deviceRevocationTranscript,
  deviceLoginTranscript,
  verifyDeviceAuthorization,
  type DeviceAuthorization,
} from "./device-authorization";
import { verifyDeviceSignature, verifyIdentitySignature } from "./crypto/signatures";

export const ENROLLMENT_CHALLENGE_TTL_MS = 5 * 60 * 1000;
export const MAX_ENROLLMENT_CHALLENGES = 8;
export const MAX_REGISTERED_DEVICES = 64;

function hex(bytes: Uint8Array): string {
  return Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join("");
}

function snapshot(device: DeviceAuthorization): DeviceAuthorization {
  return {
    deviceId: device.deviceId.slice(), type: device.type,
    identityKey: device.identityKey.slice(), authKey: device.authKey.slice(),
    accountSignature: device.accountSignature.slice(), identitySignature: device.identitySignature.slice(),
    authSignature: device.authSignature.slice(),
  };
}

export type EnrollmentResult = "registered" | "bad_proof" | "challenge_invalid" | "device_exists" | "full" | "not_allowed";
export type RevocationResult = "revoked" | "bad_proof" | "challenge_invalid" | "not_active";

/** One instance for one authenticated account's Durable Object storage. */
export class DeviceRegistry {
  private readonly accountKey: Uint8Array;

  constructor(private readonly storage: DurableObjectStorage, accountKey: Uint8Array) {
    if (accountKey.length !== ACCOUNT_KEY_BYTES) throw new RangeError("invalid account key");
    this.accountKey = accountKey.slice();
    const sql = storage.sql;
    sql.exec("CREATE TABLE IF NOT EXISTS md_registry_account (id INTEGER PRIMARY KEY CHECK (id = 1), account_key TEXT NOT NULL)");
    storage.transactionSync(() => {
      sql.exec("INSERT OR IGNORE INTO md_registry_account (id, account_key) VALUES (1, ?)", hex(this.accountKey));
      if (sql.exec("SELECT account_key FROM md_registry_account WHERE id = 1").one().account_key !== hex(this.accountKey)) {
        throw new Error("registry account mismatch");
      }
    });
    sql.exec(`CREATE TABLE IF NOT EXISTS md_enrollment_challenges (
      nonce TEXT PRIMARY KEY, expires INTEGER NOT NULL
    )`);
    sql.exec(`CREATE TABLE IF NOT EXISTS md_devices (
      device_id TEXT PRIMARY KEY, type TEXT NOT NULL, identity_key BLOB NOT NULL,
      auth_key BLOB NOT NULL, challenge BLOB NOT NULL, account_signature BLOB NOT NULL,
      identity_signature BLOB NOT NULL, auth_signature BLOB NOT NULL,
      created_at INTEGER NOT NULL,
      revoked_at INTEGER, revoke_challenge BLOB, revoke_signature BLOB
    )`);
    // Experimental databases from the initial registry did not have revocation fields.
    const columns = new Set(sql.exec("SELECT name FROM pragma_table_info('md_devices')").toArray().map((row) => row.name));
    for (const column of ["revoked_at", "revoke_challenge", "revoke_signature"]) {
      if (!columns.has(column)) sql.exec(`ALTER TABLE md_devices ADD COLUMN ${column} ${column === "revoked_at" ? "INTEGER" : "BLOB"}`);
    }
  }

  /** Call only after authorizing this account to create an enrollment challenge. */
  issueChallenge(): Uint8Array | null {
    const sql = this.storage.sql;
    return this.storage.transactionSync(() => {
      const now = Date.now();
      sql.exec("DELETE FROM md_enrollment_challenges WHERE expires <= ?", now);
      const count = Number(sql.exec("SELECT COUNT(*) AS n FROM md_enrollment_challenges").one().n);
      if (count >= MAX_ENROLLMENT_CHALLENGES) return null;
      const challenge = crypto.getRandomValues(new Uint8Array(DEVICE_CHALLENGE_BYTES));
      sql.exec("INSERT INTO md_enrollment_challenges (nonce, expires) VALUES (?, ?)", hex(challenge), now + ENROLLMENT_CHALLENGE_TTL_MS);
      return challenge;
    });
  }

  /**
   * Verify a candidate, then atomically consume the unexpired challenge and
   * insert the signed record. Socket authentication, prekeys, account
   * lifecycle, rate limits and discovery are NOT implemented here.
   */
  async enroll(challenge: Uint8Array, candidate: DeviceAuthorization, stillAllowed: () => boolean = () => true): Promise<EnrollmentResult> {
    const nonce = challenge.slice();
    const entry = snapshot(candidate);
    if (nonce.length !== DEVICE_CHALLENGE_BYTES) return "challenge_invalid";
    if (!(await verifyDeviceAuthorization(this.accountKey, nonce, entry))) return "bad_proof";
    const sql = this.storage.sql;
    return this.storage.transactionSync(() => {
      if (!stillAllowed()) return "not_allowed";
      const now = Date.now();
      const pending = sql.exec("SELECT 1 FROM md_enrollment_challenges WHERE nonce = ? AND expires > ?", hex(nonce), now).toArray();
      if (pending.length !== 1) return "challenge_invalid";
      const id = hex(entry.deviceId);
      if (sql.exec("SELECT 1 FROM md_devices WHERE device_id = ?", id).toArray().length) return "device_exists";
      const count = Number(sql.exec("SELECT COUNT(*) AS n FROM md_devices").one().n);
      if (count >= MAX_REGISTERED_DEVICES) return "full";
      sql.exec(`INSERT INTO md_devices
        (device_id, type, identity_key, auth_key, challenge, account_signature, identity_signature, auth_signature, created_at)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)`, id, entry.type, entry.identityKey, entry.authKey, nonce,
        entry.accountSignature, entry.identitySignature, entry.authSignature, now);
      sql.exec("DELETE FROM md_enrollment_challenges WHERE nonce = ?", hex(nonce));
      return "registered";
    });
  }

  /** Whether this exact device is still active; callers must recheck for each operation. */
  isActive(deviceId: Uint8Array): boolean {
    if (deviceId.length !== DEVICE_ID_BYTES) return false;
    return this.storage.sql.exec("SELECT 1 FROM md_devices WHERE device_id = ? AND revoked_at IS NULL", hex(deviceId)).toArray().length > 0;
  }

  /**
   * Check a device login proof. The calling socket must issue a fresh nonce,
   * consume it before verification, enforce expiry and recheck revocation on
   * every privileged operation. A true result alone is not a session.
   */
  async authenticate(deviceId: Uint8Array, nonce: Uint8Array, signature: Uint8Array): Promise<boolean> {
    const id = deviceId.slice();
    const challenge = nonce.slice();
    const proof = signature.slice();
    if (id.length !== DEVICE_ID_BYTES || challenge.length !== DEVICE_CHALLENGE_BYTES) return false;
    const sql = this.storage.sql;
    const row = sql.exec("SELECT auth_key FROM md_devices WHERE device_id = ? AND revoked_at IS NULL", hex(id)).toArray()[0];
    if (!row) return false;
    const key = new Uint8Array(row.auth_key as ArrayBuffer);
    if (!(await verifyDeviceSignature(key, deviceLoginTranscript(this.accountKey, id, challenge), proof))) return false;
    const current = sql.exec("SELECT auth_key FROM md_devices WHERE device_id = ? AND revoked_at IS NULL", hex(id)).toArray()[0];
    if (!current) return false;
    const currentKey = new Uint8Array(current.auth_key as ArrayBuffer);
    return key.length === currentKey.length && key.every((byte, index) => byte === currentKey[index]);
  }

  /**
   * Revoke only with an account signature and a live single-use challenge.
   * Revocation and deletion of this device's experimental queue are atomic.
   * A future transport must also close sockets, revoke tokens, clear push and
   * prekeys, publish signed registry state, and handle account lifecycle.
   */
  async revoke(challenge: Uint8Array, deviceId: Uint8Array, signature: Uint8Array): Promise<RevocationResult> {
    const nonce = challenge.slice();
    const id = deviceId.slice();
    const proof = signature.slice();
    if (nonce.length !== DEVICE_CHALLENGE_BYTES || id.length !== DEVICE_ID_BYTES) return "challenge_invalid";
    const transcript = deviceRevocationTranscript(this.accountKey, id, nonce);
    if (!(await verifyIdentitySignature(this.accountKey, transcript, proof))) return "bad_proof";
    const sql = this.storage.sql;
    return this.storage.transactionSync(() => {
      const now = Date.now();
      if (!sql.exec("SELECT 1 FROM md_enrollment_challenges WHERE nonce = ? AND expires > ?", hex(nonce), now).toArray().length) {
        return "challenge_invalid";
      }
      const device = hex(id);
      if (!sql.exec("SELECT 1 FROM md_devices WHERE device_id = ? AND revoked_at IS NULL", device).toArray().length) {
        return "not_active";
      }
      sql.exec("UPDATE md_devices SET revoked_at = ?, revoke_challenge = ?, revoke_signature = ? WHERE device_id = ?", now, nonce, proof, device);
      for (const table of ["mdq_messages", "mdq_dedup", "md_prekeys", "md_otks", "md_otk_ids"]) {
        if (sql.exec("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ?", table).toArray().length) {
          sql.exec(`DELETE FROM ${table} WHERE device_id = ?`, device);
        }
      }
      sql.exec("DELETE FROM md_enrollment_challenges WHERE nonce = ?", hex(nonce));
      return "revoked";
    });
  }
}
