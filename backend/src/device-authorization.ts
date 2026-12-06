// Experimental Phase 1 transcript primitive. Not wired to any relay route.
// The Android implementation is crypto/DeviceAuthorization.kt. This layout is
// not a complete enrollment protocol: callers must authenticate the account,
// verify proof of possession, and enforce a fresh, single-use challenge.

import { verifyDeviceSignature, verifyIdentitySignature } from "./crypto/signatures";

const LABEL = new TextEncoder().encode("maun:device-authorize:v1\n");
const REVOKE_LABEL = new TextEncoder().encode("maun:device-revoke:v1\n");
const DEVICE_LOGIN_LABEL = new TextEncoder().encode("maun:device-login:v1\n");
export const ACCOUNT_KEY_BYTES = 32;
export const DEVICE_ID_BYTES = 16;
export const DEVICE_IDENTITY_BYTES = 32;
export const DEVICE_AUTH_KEY_BYTES = 91; // P-256 SubjectPublicKeyInfo
export const DEVICE_CHALLENGE_BYTES = 32;

export type DeviceType = "phone" | "web" | "desktop" | "bot";
const TYPE_BYTE: Record<DeviceType, number> = { phone: 1, web: 2, desktop: 3, bot: 4 };

/** Canonical bytes for an account signature; sizes alone do not validate keys. */
export function deviceAuthorizationTranscript(
  accountKey: Uint8Array,
  deviceId: Uint8Array,
  type: DeviceType,
  identityKey: Uint8Array,
  authKey: Uint8Array,
  challenge: Uint8Array,
): Uint8Array {
  if (accountKey.length !== ACCOUNT_KEY_BYTES || deviceId.length !== DEVICE_ID_BYTES ||
      identityKey.length !== DEVICE_IDENTITY_BYTES || authKey.length !== DEVICE_AUTH_KEY_BYTES ||
      challenge.length !== DEVICE_CHALLENGE_BYTES || !Object.hasOwn(TYPE_BYTE, type)) {
    throw new RangeError("invalid device authorization fields");
  }
  const parts = [LABEL, accountKey, deviceId, Uint8Array.of(TYPE_BYTE[type]), identityKey, authKey, challenge];
  const out = new Uint8Array(parts.reduce((size, part) => size + part.length, 0));
  let offset = 0;
  for (const part of parts) {
    out.set(part, offset);
    offset += part.length;
  }
  return out;
}

export type DeviceAuthorization = {
  deviceId: Uint8Array;
  type: DeviceType;
  identityKey: Uint8Array;
  authKey: Uint8Array;
  accountSignature: Uint8Array;
  identitySignature: Uint8Array;
  authSignature: Uint8Array;
};

/**
 * Verify the account's authorization and both device proofs of possession.
 * The expected account and challenge must come from authenticated server state,
 * never from the request. A true result is NOT authorization to register by
 * itself: the caller must enforce a short-lived single-use challenge atomically
 * with the write, validate registry policy, and use immutable request data.
 * Not connected to the existing wire protocol.
 */
export async function verifyDeviceAuthorization(
  accountKey: Uint8Array,
  challenge: Uint8Array,
  candidate: DeviceAuthorization,
): Promise<boolean> {
  // Copy before the first await so all checks operate on the same bytes.
  const account = accountKey.slice();
  const identity = candidate.identityKey.slice();
  const auth = candidate.authKey.slice();
  const accountSignature = candidate.accountSignature.slice();
  const identitySignature = candidate.identitySignature.slice();
  const authSignature = candidate.authSignature.slice();
  let transcript: Uint8Array;
  try {
    transcript = deviceAuthorizationTranscript(account, candidate.deviceId.slice(), candidate.type, identity, auth, challenge.slice());
  } catch {
    return false;
  }
  if (!(await verifyIdentitySignature(account, transcript, accountSignature))) return false;
  if (!(await verifyIdentitySignature(identity, transcript, identitySignature))) return false;
  return verifyDeviceSignature(auth, transcript, authSignature);
}

/** Experimental account-signed revocation, bound to a single-use challenge. */
export function deviceRevocationTranscript(accountKey: Uint8Array, deviceId: Uint8Array, challenge: Uint8Array): Uint8Array {
  if (accountKey.length !== ACCOUNT_KEY_BYTES || deviceId.length !== DEVICE_ID_BYTES || challenge.length !== DEVICE_CHALLENGE_BYTES) {
    throw new RangeError("invalid revocation fields");
  }
  const out = new Uint8Array(REVOKE_LABEL.length + accountKey.length + deviceId.length + challenge.length);
  let offset = 0;
  for (const part of [REVOKE_LABEL, accountKey, deviceId, challenge]) {
    out.set(part, offset);
    offset += part.length;
  }
  return out;
}

/** Device login proof. The socket must issue and consume a fresh nonce itself. */
export function deviceLoginTranscript(accountKey: Uint8Array, deviceId: Uint8Array, nonce: Uint8Array): Uint8Array {
  if (accountKey.length !== ACCOUNT_KEY_BYTES || deviceId.length !== DEVICE_ID_BYTES || nonce.length !== DEVICE_CHALLENGE_BYTES) {
    throw new RangeError("invalid device login fields");
  }
  const out = new Uint8Array(DEVICE_LOGIN_LABEL.length + accountKey.length + deviceId.length + nonce.length);
  let offset = 0;
  for (const part of [DEVICE_LOGIN_LABEL, accountKey, deviceId, nonce]) {
    out.set(part, offset);
    offset += part.length;
  }
  return out;
}
