import { env, evictDurableObject, runInDurableObject } from "cloudflare:test";
import { describe, expect, it } from "vitest";
import { deviceAuthorizationTranscript, deviceLoginTranscript, deviceRevocationTranscript } from "../src/device-authorization";
import { DeviceRegistry } from "../src/device-registry";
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
    const stub = env.MAILBOX.get(env.MAILBOX.idFromName(data.user.id));
    await runInDurableObject(stub, async (_, state) => {
      const registry = new DeviceRegistry(state.storage, data.user.identity.publicKey);
      const nonce = registry.issueChallenge()!;
      const revoke = deviceRevocationTranscript(data.user.identity.publicKey, data.deviceId, nonce);
      expect(await registry.revoke(nonce, data.deviceId, await data.user.identity.sign(revoke))).toBe("revoked");
    });
    live.sendJson({ t: "echo", id: "e", body: "" });
    await expectRefused(live, "bad_signature");
    const again = await connect(data.user.id);
    const loginMessage = deviceLoginTranscript(data.user.identity.publicKey, data.deviceId, again.nonce);
    again.inbox.sendJson({ t: "md_login", deviceId: toBase64(data.deviceId), sig: toBase64(await data.auth.sign(loginMessage)) });
    await expectRefused(again.inbox, "bad_signature");
    await hangUp(data.primary);
  });
});
