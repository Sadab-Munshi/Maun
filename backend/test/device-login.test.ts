import { env, evictDurableObject, runInDurableObject } from "cloudflare:test";
import { describe, expect, it } from "vitest";
import { deviceAuthorizationTranscript, deviceLoginTranscript, deviceRevocationTranscript } from "../src/device-authorization";
import { CLOSE_REPLACED, EC_KEY_BYTES, KYBER_KEY_BYTES, fromBase64, toBase64 } from "../src/protocol";
import { connect, expectRefused, hangUp, login, makeDevice, makeIdentity, randomBytes, registered, sendMessage } from "./helpers";

async function setup() {
  const user = await registered();
  const primary = await login(user.identity, user.device);
  primary.sendJson({ t: "md_challenge", id: "c" });
  const challenge = fromBase64((await primary.nextJson()).nonce, 32)!;
  const identity = await makeIdentity();
  const auth = await makeDevice();
  const deviceId = randomBytes(16);
  const signed = deviceAuthorizationTranscript(user.identity.publicKey, deviceId, "phone", identity.publicKey, auth.spki, challenge);
  primary.sendJson({
    t: "md_enroll", id: "e", nonce: toBase64(challenge), deviceId: toBase64(deviceId), deviceType: "phone",
    identityKey: toBase64(identity.publicKey), authKey: toBase64(auth.spki), accountSig: toBase64(await user.identity.sign(signed)),
    identitySig: toBase64(await identity.sign(signed)), authSig: toBase64(await auth.sign(signed)),
  });
  expect(await primary.nextJson()).toEqual({ t: "md_enrolled", id: "e" });
  return { user, primary, deviceId, auth, identity };
}

async function companion(data: Awaited<ReturnType<typeof setup>>) {
  const connection = await connect(data.user.id);
  const signed = deviceLoginTranscript(data.user.identity.publicKey, data.deviceId, connection.nonce);
  connection.inbox.sendJson({ t: "md_login", deviceId: toBase64(data.deviceId), sig: toBase64(await data.auth.sign(signed)) });
  expect(await connection.inbox.nextJson()).toEqual({ t: "md_ready" });
  return connection.inbox;
}

describe("companion login", () => {
  it("allows the primary and companion sockets together without exposing the primary queue", async () => {
    const data = await setup();
    const other = await companion(data);
    await evictDurableObject(env.MAILBOX.get(env.MAILBOX.idFromName(data.user.id)));
    other.sendJson({ t: "echo", id: "after-eviction", body: "ok" });
    expect(await other.nextJson()).toMatchObject({ t: "echo", id: "after-eviction" });
    const sender = await registered();
    const senderLink = await login(sender.identity, sender.device);
    expect(await sendMessage(senderLink, data.user.id, randomBytes(10), 2)).toMatchObject({ t: "stored" });
    const primaryMessage = await data.primary.nextJson();
    expect(primaryMessage).toMatchObject({ t: "msg" });
    other.sendJson({ t: "ack", seq: primaryMessage.seq });
    expect(await other.nextJson()).toEqual({ t: "error", code: "not_authenticated" });
    other.sendJson({ t: "echo", id: "c", body: "ok" });
    expect(await other.nextJson()).toMatchObject({ t: "echo", id: "c" });
    const stub = env.MAILBOX.get(env.MAILBOX.idFromName(data.user.id));
    const count = await runInDurableObject(stub, (_, state) => state.storage.sql.exec("SELECT COUNT(*) AS n FROM queue").one().n);
    expect(count).toBe(1);
    data.primary.sendJson({ t: "ack", seq: primaryMessage.seq });
    data.primary.sendJson({ t: "echo", id: "p", body: "ok" });
    expect(await data.primary.nextJson()).toMatchObject({ t: "echo", id: "p" });
    await hangUp(senderLink);
    await hangUp(data.primary);
    await hangUp(other);
  });

  it("returns signed device records only to authenticated discovery requests", async () => {
    const data = await setup();
    const companionLink = await companion(data);
    const stranger = await registered();
    const requester = await login(stranger.identity, stranger.device);
    requester.sendJson({ t: "md_devices", id: "list", of: data.user.id });
    const response = await requester.nextJson();
    expect(response).toMatchObject({ t: "md_devices", id: "list", of: data.user.id, devices: [{ deviceId: toBase64(data.deviceId), deviceType: "phone", revocation: null }] });
    const record = (response.devices as { identityKey: string; authKey: string; nonce: string; accountSig: string }[])[0]!;
    const transcript = deviceAuthorizationTranscript(data.user.identity.publicKey, data.deviceId, "phone", fromBase64(record.identityKey, 32)!, fromBase64(record.authKey, 91)!, fromBase64(record.nonce, 32)!);
    const { verifyIdentitySignature } = await import("../src/crypto/signatures");
    expect(await verifyIdentitySignature(data.user.identity.publicKey, transcript, fromBase64(record.accountSig, 64)!)).toBe(true);
    companionLink.sendJson({ t: "md_devices", id: "own", of: data.user.id });
    expect(await companionLink.nextJson()).toMatchObject({ t: "md_devices", id: "own", devices: [{ deviceId: toBase64(data.deviceId) }] });
    requester.sendJson({ t: "md_devices", id: "bad", of: "bad" });
    expect(await requester.nextJson()).toEqual({ t: "error", code: "bad_frame" });
    data.primary.sendJson({ t: "md_challenge", id: "c2" });
    const nonce = fromBase64((await data.primary.nextJson()).nonce, 32)!;
    const revoke = deviceRevocationTranscript(data.user.identity.publicKey, data.deviceId, nonce);
    data.primary.sendJson({ t: "md_revoke", id: "r", deviceId: toBase64(data.deviceId), nonce: toBase64(nonce), accountSig: toBase64(await data.user.identity.sign(revoke)) });
    expect(await data.primary.nextJson()).toEqual({ t: "md_revoked", id: "r" });
    await expectRefused(companionLink, "bad_signature");
    requester.sendJson({ t: "md_devices", id: "after", of: data.user.id });
    const after = await requester.nextJson();
    const proof = (after.devices as { revocation: { nonce: string; accountSig: string } }[])[0]!.revocation;
    expect(proof.nonce).toBe(toBase64(nonce));
    expect(await verifyIdentitySignature(data.user.identity.publicKey, revoke, fromBase64(proof.accountSig, 64)!)).toBe(true);
    const unauthenticated = await connect(data.user.id);
    unauthenticated.inbox.sendJson({ t: "md_devices", id: "list", of: data.user.id });
    await expectRefused(unauthenticated.inbox, "not_authenticated");
    await hangUp(requester);
    await hangUp(data.primary);
  });

  it("authenticates prekey publishers and consumes per-device one-time keys once", async () => {
    const data = await setup();
    const device = await companion(data);
    const sender = await registered();
    const senderLink = await login(sender.identity, sender.device);
    const spk = randomBytes(EC_KEY_BYTES);
    const kpk = randomBytes(KYBER_KEY_BYTES);
    const publish = { t: "md_put_keys", id: "pub", regId: 42,
      spk: { id: 1, key: toBase64(spk), sig: toBase64(await data.identity.sign(spk)) },
      kpk: { id: 2, key: toBase64(kpk), sig: toBase64(await data.identity.sign(kpk)) } };
    data.primary.sendJson(publish);
    expect(await data.primary.nextJson()).toEqual({ t: "failed", id: "pub", code: "device_not_allowed" });
    device.sendJson({ ...publish, spk: { ...publish.spk, sig: toBase64(randomBytes(64)) } });
    expect(await device.nextJson()).toEqual({ t: "failed", id: "pub", code: "device_bad_proof" });
    device.sendJson(publish);
    expect(await device.nextJson()).toEqual({ t: "md_keys_saved", id: "pub" });
    const otk = toBase64(randomBytes(EC_KEY_BYTES));
    const put = { t: "md_put_otks", id: "otk", keys: [{ id: 7, key: otk }] };
    device.sendJson(put);
    expect(await device.nextJson()).toEqual({ t: "md_keys_saved", id: "otk" });
    const id = Array.from(data.deviceId, (b) => b.toString(16).padStart(2, "0")).join("");
    const get = { t: "md_get_keys", id: "get", of: data.user.id, deviceId: id };
    senderLink.sendJson(get);
    expect(await senderLink.nextJson()).toMatchObject({ t: "md_keys", id: "get", of: data.user.id, deviceId: id, regId: 42, otk: { id: 7, key: otk } });
    device.sendJson(put);
    expect(await device.nextJson()).toEqual({ t: "md_keys_saved", id: "otk" });
    senderLink.sendJson(get);
    expect(await senderLink.nextJson()).toMatchObject({ t: "md_keys", id: "get", otk: null });
    senderLink.sendJson({ ...get, deviceId: "not-an-id" });
    expect(await senderLink.nextJson()).toEqual({ t: "error", code: "bad_frame" });
    data.primary.sendJson({ t: "md_challenge", id: "revoke-c" });
    const nonce = fromBase64((await data.primary.nextJson()).nonce, 32)!;
    const revoke = deviceRevocationTranscript(data.user.identity.publicKey, data.deviceId, nonce);
    data.primary.sendJson({ t: "md_revoke", id: "revoke", deviceId: toBase64(data.deviceId), nonce: toBase64(nonce), accountSig: toBase64(await data.user.identity.sign(revoke)) });
    expect(await data.primary.nextJson()).toEqual({ t: "md_revoked", id: "revoke" });
    await expectRefused(device, "bad_signature");
    senderLink.sendJson(get);
    expect(await senderLink.nextJson()).toEqual({ t: "failed", id: "get", code: "device_not_active" });
    await hangUp(data.primary);
    await hangUp(senderLink);
  });

  it("routes ciphertext to one device, persists retries and scopes acknowledgements", async () => {
    const alice = await setup();
    const bob = await setup();
    const a = await companion(alice);
    let b = await companion(bob);
    const hex = (value: Uint8Array) => Array.from(value, (v) => v.toString(16).padStart(2, "0")).join("");
    const frame = { t: "md_send", id: "send", to: bob.user.id, deviceId: hex(bob.deviceId), messageId: hex(randomBytes(16)), kind: 3, body: toBase64(randomBytes(50)) };
    alice.primary.sendJson(frame);
    expect(await alice.primary.nextJson()).toEqual({ t: "failed", id: "send", code: "device_not_allowed" });
    a.sendJson(frame);
    expect(await a.nextJson()).toEqual({ t: "md_stored", id: "send" });
    a.sendJson(frame);
    expect(await a.nextJson()).toEqual({ t: "md_stored", id: "send" });
    a.sendJson({ ...frame, body: toBase64(randomBytes(50)) });
    expect(await a.nextJson()).toEqual({ t: "failed", id: "send", code: "device_conflict" });
    a.sendJson({ t: "md_poll", id: "own" });
    expect(await a.nextJson()).toEqual({ t: "md_delivery", id: "own", message: null });
    b.sendJson({ t: "md_poll", id: "poll" });
    const response = await b.nextJson();
    const message = response.message as { seq: number; token: string; from: string; senderDevice: string; body: string };
    expect(message).toMatchObject({ from: alice.user.id, senderDevice: hex(alice.deviceId), body: frame.body });
    a.sendJson({ t: "md_ack", id: "wrong-device", seq: message.seq, token: message.token });
    expect(await a.nextJson()).toEqual({ t: "failed", id: "wrong-device", code: "device_bad_ack" });
    b.sendJson({ t: "md_ack", id: "wrong-token", seq: message.seq, token: "0".repeat(32) });
    expect(await b.nextJson()).toEqual({ t: "failed", id: "wrong-token", code: "device_bad_ack" });
    await hangUp(b);
    b = await companion(bob);
    b.sendJson({ t: "md_poll", id: "again" });
    expect(await b.nextJson()).toMatchObject({ t: "md_delivery", id: "again", message });
    b.sendJson({ t: "md_ack", id: "ack", seq: message.seq, token: message.token });
    expect(await b.nextJson()).toEqual({ t: "md_acked", id: "ack" });
    a.sendJson(frame);
    expect(await a.nextJson()).toEqual({ t: "md_stored", id: "send" });
    b.sendJson({ t: "md_poll", id: "empty" });
    expect(await b.nextJson()).toEqual({ t: "md_delivery", id: "empty", message: null });
    await hangUp(a); await hangUp(b); await hangUp(alice.primary); await hangUp(bob.primary);
  });

  it("schedules and clears device ciphertext and retry tombstones on expiry", async () => {
    const data = await setup();
    const socket = await companion(data);
    const id = Array.from(data.deviceId, (b) => b.toString(16).padStart(2, "0")).join("");
    socket.sendJson({ t: "md_send", id: "send", to: data.user.id, deviceId: id, messageId: "c".repeat(32), kind: 2, body: toBase64(randomBytes(8)) });
    expect(await socket.nextJson()).toEqual({ t: "md_stored", id: "send" });
    const stub = env.MAILBOX.get(env.MAILBOX.idFromName(data.user.id));
    await runInDurableObject(stub, async (obj, state) => {
      expect(await state.storage.getAlarm()).not.toBeNull();
      state.storage.sql.exec("UPDATE mdq_messages SET expires = ?", Date.now() - 1);
      state.storage.sql.exec("UPDATE mdq_dedup SET expires = ?", Date.now() - 1);
      await obj.alarm();
      expect(Number(state.storage.sql.exec("SELECT COUNT(*) AS n FROM mdq_messages").one().n)).toBe(0);
      expect(Number(state.storage.sql.exec("SELECT COUNT(*) AS n FROM mdq_dedup").one().n)).toBe(0);
    });
    await hangUp(socket); await hangUp(data.primary);
  });

  it("only replaces the same device and leaves the primary connected", async () => {
    const data = await setup();
    const first = await companion(data);
    const second = await companion(data);
    expect((await first.closed).code).toBe(CLOSE_REPLACED);
    data.primary.sendJson({ t: "echo", id: "p", body: "ok" });
    expect(await data.primary.nextJson()).toMatchObject({ t: "echo", id: "p" });
    // A new primary login also leaves the companion online.
    const newPrimary = await login(data.user.identity, data.user.device);
    expect((await data.primary.closed).code).toBe(CLOSE_REPLACED);
    second.sendJson({ t: "echo", id: "c", body: "ok" });
    expect(await second.nextJson()).toMatchObject({ t: "echo", id: "c" });
    await hangUp(newPrimary);
    await hangUp(second);
  });

  it("rejects forged signatures and checks revocation on an established socket", async () => {
    const data = await setup();
    const attempt = await connect(data.user.id);
    const badKey = await makeDevice();
    const transcript = deviceLoginTranscript(data.user.identity.publicKey, data.deviceId, attempt.nonce);
    attempt.inbox.sendJson({ t: "md_login", deviceId: toBase64(data.deviceId), sig: toBase64(await badKey.sign(transcript)) });
    await expectRefused(attempt.inbox, "bad_signature");
    const live = await companion(data);
    live.sendJson({ t: "md_challenge", id: "forbidden" });
    expect(await live.nextJson()).toEqual({ t: "error", code: "not_authenticated" });
    data.primary.sendJson({ t: "md_challenge", id: "revoke-challenge" });
    const nonce = fromBase64((await data.primary.nextJson()).nonce, 32)!;
    const signedRevoke = deviceRevocationTranscript(data.user.identity.publicKey, data.deviceId, nonce);
    const frame = { t: "md_revoke", id: "revoke", deviceId: toBase64(data.deviceId), nonce: toBase64(nonce), accountSig: toBase64(await data.user.identity.sign(signedRevoke)) };
    data.primary.sendJson({ ...frame, accountSig: toBase64(randomBytes(64)) });
    expect(await data.primary.nextJson()).toEqual({ t: "failed", id: "revoke", code: "device_bad_proof" });
    data.primary.sendJson(frame);
    expect(await data.primary.nextJson()).toEqual({ t: "md_revoked", id: "revoke" });
    await expectRefused(live, "bad_signature");
    data.primary.sendJson(frame);
    expect(await data.primary.nextJson()).toEqual({ t: "failed", id: "revoke", code: "device_challenge_invalid" });
    const again = await connect(data.user.id);
    const loginMessage = deviceLoginTranscript(data.user.identity.publicKey, data.deviceId, again.nonce);
    again.inbox.sendJson({ t: "md_login", deviceId: toBase64(data.deviceId), sig: toBase64(await data.auth.sign(loginMessage)) });
    await expectRefused(again.inbox, "bad_signature");
    await hangUp(data.primary);
  });
});
