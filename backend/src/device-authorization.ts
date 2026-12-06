// Experimental Phase 1 transcript primitive. Not wired to any relay route.
// The Android implementation is crypto/DeviceAuthorization.kt. This layout is
// not a complete enrollment protocol: callers must authenticate the account,
// verify proof of possession, and enforce a fresh, single-use challenge.

const LABEL = new TextEncoder().encode("maun:device-authorize:v1\n");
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
