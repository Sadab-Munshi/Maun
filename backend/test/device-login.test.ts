import { env, evictDurableObject, runInDurableObject } from "cloudflare:test";
import { describe, expect, it } from "vitest";
import { deviceAuthorizationTranscript, deviceLoginTranscript, deviceRevocationTranscript } from "../src/device-authorization";
import { CLOSE_REPLACED, fromBase64, toBase64 } from "../src/protocol";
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
  return { user, primary, deviceId, auth };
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
