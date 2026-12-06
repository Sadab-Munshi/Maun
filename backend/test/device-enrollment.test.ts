import { env, runInDurableObject } from "cloudflare:test";
import { describe, expect, it } from "vitest";
import { deviceAuthorizationTranscript } from "../src/device-authorization";
import { fromBase64, toBase64 } from "../src/protocol";
import { connect, expectRefused, hangUp, login, makeDevice, makeIdentity, randomBytes, registered } from "./helpers";

async function candidate(owner: Awaited<ReturnType<typeof makeIdentity>>, nonce: Uint8Array) {
  const identity = await makeIdentity();
  const auth = await makeDevice();
  const deviceId = randomBytes(16);
  const transcript = deviceAuthorizationTranscript(owner.publicKey, deviceId, "phone", identity.publicKey, auth.spki, nonce);
  return {
    t: "md_enroll", id: "enroll", nonce: toBase64(nonce), deviceId: toBase64(deviceId), deviceType: "phone",
    identityKey: toBase64(identity.publicKey), authKey: toBase64(auth.spki),
    accountSig: toBase64(await owner.sign(transcript)), identitySig: toBase64(await identity.sign(transcript)), authSig: toBase64(await auth.sign(transcript)),
  };
}

describe("device enrollment over the account socket", () => {
  it("accepts a signed enrollment and rejects replay and forged account authorization", async () => {
    const user = await registered();
    const inbox = await login(user.identity, user.device);
    inbox.sendJson({ t: "md_challenge", id: "challenge" });
    const answer = await inbox.nextJson();
    expect(answer).toMatchObject({ t: "md_challenge", id: "challenge" });
    const nonce = fromBase64(answer.nonce, 32)!;
    const frame = await candidate(user.identity, nonce);
    inbox.sendJson({ ...frame, accountSig: toBase64(randomBytes(64)) });
    expect(await inbox.nextJson()).toEqual({ t: "failed", id: "enroll", code: "device_bad_proof" });
    inbox.sendJson(frame);
    expect(await inbox.nextJson()).toEqual({ t: "md_enrolled", id: "enroll" });
    inbox.sendJson(frame);
    expect(await inbox.nextJson()).toEqual({ t: "failed", id: "enroll", code: "device_challenge_invalid" });
    await hangUp(inbox);
  });

  it("requires login and strictly rejects malformed fields", async () => {
    const user = await registered();
    const { inbox } = await connect(user.id);
    inbox.sendJson({ t: "md_challenge", id: "challenge" });
    await expectRefused(inbox, "not_authenticated");
    const online = await login(user.identity, user.device);
    online.sendJson({ t: "md_enroll", id: "bad", deviceType: "phone" });
    expect(await online.nextJson()).toEqual({ t: "error", code: "bad_frame" });
    await hangUp(online);
  });

  it("clears device records when an account is retired", async () => {
    const user = await registered();
    const inbox = await login(user.identity, user.device);
    inbox.sendJson({ t: "md_challenge", id: "challenge" });
    const answer = await inbox.nextJson();
    const frame = await candidate(user.identity, fromBase64(answer.nonce, 32)!);
    inbox.sendJson(frame);
    expect(await inbox.nextJson()).toEqual({ t: "md_enrolled", id: "enroll" });
    const stub = env.MAILBOX.get(env.MAILBOX.idFromName(user.id));
    await stub.retire();
    const counts = await runInDurableObject(stub, (_, state) => ({
      devices: state.storage.sql.exec("SELECT COUNT(*) AS n FROM md_devices").one().n,
      challenges: state.storage.sql.exec("SELECT COUNT(*) AS n FROM md_enrollment_challenges").one().n,
    }));
    expect(counts).toEqual({ devices: 0, challenges: 0 });
  });
});
