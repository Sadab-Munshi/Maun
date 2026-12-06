// Experimental per-device prekey storage used by the device socket operations.
// Callers must authenticate and rate-limit publishers and fetchers. Fetchers
// must independently verify device certificates and prekeys.
import { verifyIdentitySignature } from "./crypto/signatures";
import { EC_KEY_BYTES, KYBER_KEY_BYTES, SIGNATURE_BYTES, MAX_ONE_TIME_KEYS, MAX_ONE_TIME_KEYS_PER_FRAME, type KeyBundle, type OneTimeKey, type SignedKey } from "./protocol";

function deviceId(id: string): boolean { return /^[0-9a-f]{32}$/.test(id); }
function keyId(id: number): boolean { return Number.isInteger(id) && id >= 1 && id <= 0xffffff; }
function signed(key: SignedKey, size: number): boolean {
  return keyId(key.id) && key.key.length === size && key.sig.length === SIGNATURE_BYTES;
}
function copy(key: SignedKey): SignedKey { return { id: key.id, key: key.key.slice(), sig: key.sig.slice() }; }

// Never reuse a consumed one-time key ID for the same device. This bounded
// experimental history requires a future rotation policy before production.
export const MAX_DEVICE_PREKEY_IDS = 10_000;
export type PrekeyResult = "saved" | "invalid" | "bad_signature" | "not_active" | "full";

export class DevicePrekeys {
  constructor(private readonly storage: DurableObjectStorage) {
    const sql = storage.sql;
    sql.exec(`CREATE TABLE IF NOT EXISTS md_prekeys (
      device_id TEXT PRIMARY KEY, reg_id INTEGER NOT NULL,
      spk_id INTEGER NOT NULL, spk BLOB NOT NULL, spk_sig BLOB NOT NULL,
      kpk_id INTEGER NOT NULL, kpk BLOB NOT NULL, kpk_sig BLOB NOT NULL
    )`);
    sql.exec(`CREATE TABLE IF NOT EXISTS md_otks (
      device_id TEXT NOT NULL, key_id INTEGER NOT NULL, key BLOB NOT NULL,
      PRIMARY KEY (device_id, key_id)
    )`);
    sql.exec(`CREATE TABLE IF NOT EXISTS md_otk_ids (
      device_id TEXT NOT NULL, key_id INTEGER NOT NULL, PRIMARY KEY (device_id, key_id)
    )`);
    sql.exec("INSERT OR IGNORE INTO md_otk_ids (device_id, key_id) SELECT device_id, key_id FROM md_otks");
  }

  /** Save only keys signed by the device's enrolled Signal identity. */
  async publish(id: string, regId: number, spk: SignedKey, kpk: SignedKey, stillAllowed: () => boolean = () => true): Promise<PrekeyResult> {
    if (!deviceId(id) || !Number.isInteger(regId) || regId < 1 || regId > 0x3fff ||
        !signed(spk, EC_KEY_BYTES) || !signed(kpk, KYBER_KEY_BYTES)) return "invalid";
    const ec = copy(spk);
    const kyber = copy(kpk);
    const sql = this.storage.sql;
    const row = sql.exec("SELECT identity_key FROM md_devices WHERE device_id = ? AND revoked_at IS NULL", id).toArray()[0];
    if (!row) return "not_active";
    const identity = new Uint8Array(row.identity_key as ArrayBuffer);
    if (!(await verifyIdentitySignature(identity, ec.key, ec.sig)) || !(await verifyIdentitySignature(identity, kyber.key, kyber.sig))) return "bad_signature";
    return this.storage.transactionSync(() => {
      if (!stillAllowed()) return "not_active";
      const active = sql.exec("SELECT identity_key FROM md_devices WHERE device_id = ? AND revoked_at IS NULL", id).toArray()[0];
      if (!active) return "not_active";
      const current = new Uint8Array(active.identity_key as ArrayBuffer);
      if (identity.length !== current.length || identity.some((v, i) => v !== current[i])) return "not_active";
      sql.exec(`INSERT OR REPLACE INTO md_prekeys
        (device_id, reg_id, spk_id, spk, spk_sig, kpk_id, kpk, kpk_sig) VALUES (?, ?, ?, ?, ?, ?, ?, ?)`,
        id, regId, ec.id, ec.key, ec.sig, kyber.id, kyber.key, kyber.sig);
      return "saved";
    });
  }

  /** Add at most one batch of one-time keys for an active, authenticated device. */
  publishOneTime(id: string, keys: OneTimeKey[]): PrekeyResult {
    if (!deviceId(id) || keys.length < 1 || keys.length > MAX_ONE_TIME_KEYS_PER_FRAME ||
        keys.some((key) => !keyId(key.id) || key.key.length !== EC_KEY_BYTES)) return "invalid";
    return this.storage.transactionSync(() => {
      const sql = this.storage.sql;
      if (!sql.exec("SELECT 1 FROM md_devices WHERE device_id = ? AND revoked_at IS NULL", id).toArray().length) return "not_active";
      const remaining = MAX_ONE_TIME_KEYS - Number(sql.exec("SELECT COUNT(*) AS n FROM md_otks WHERE device_id = ?", id).one().n);
      const seen = new Set<number>();
      const fresh: OneTimeKey[] = [];
      for (const key of keys) {
        if (fresh.length >= remaining) break;
        if (seen.has(key.id) || sql.exec("SELECT 1 FROM md_otk_ids WHERE device_id = ? AND key_id = ?", id, key.id).toArray().length) continue;
        seen.add(key.id);
        fresh.push(key);
      }
      const used = Number(sql.exec("SELECT COUNT(*) AS n FROM md_otk_ids WHERE device_id = ?", id).one().n);
      if (used + fresh.length > MAX_DEVICE_PREKEY_IDS) return "full";
      for (const key of fresh) {
        sql.exec("INSERT INTO md_otk_ids (device_id, key_id) VALUES (?, ?)", id, key.id);
        sql.exec("INSERT INTO md_otks (device_id, key_id, key) VALUES (?, ?, ?)", id, key.id, key.key);
      }
      return "saved";
    });
  }

  /** Atomically consume at most one one-time key from this device's bundle. */
  take(id: string): KeyBundle | "invalid" | "not_active" | "no_keys" {
    if (!deviceId(id)) return "invalid";
    return this.storage.transactionSync(() => {
      const sql = this.storage.sql;
      if (!sql.exec("SELECT 1 FROM md_devices WHERE device_id = ? AND revoked_at IS NULL", id).toArray().length) return "not_active";
      const row = sql.exec("SELECT * FROM md_prekeys WHERE device_id = ?", id).toArray()[0];
      if (!row) return "no_keys";
      const otk = sql.exec("DELETE FROM md_otks WHERE device_id = ? AND key_id = (SELECT MIN(key_id) FROM md_otks WHERE device_id = ?) RETURNING key_id, key", id, id).toArray()[0];
      const bytes = (value: unknown) => new Uint8Array(value as ArrayBuffer);
      return {
        regId: row.reg_id as number,
        spk: { id: row.spk_id as number, key: bytes(row.spk), sig: bytes(row.spk_sig) },
        kpk: { id: row.kpk_id as number, key: bytes(row.kpk), sig: bytes(row.kpk_sig) },
        otk: otk ? { id: otk.key_id as number, key: bytes(otk.key) } : null,
      };
    });
  }
}
