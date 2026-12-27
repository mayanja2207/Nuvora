import test from "node:test";
import assert from "node:assert/strict";
import {
  normalizeUsername,
  normalizeEmail,
  normalizePhoneNumber,
  validGroupName,
  validPassword,
  validResetCode,
  validMessage,
  validNativeEnvelope,
  validNativeGroupEnvelopes,
  validNativePublicKey,
  validNickname,
  validReport,
  validUserId,
} from "../server/validation.js";

test("nickname validation trims and normalizes whitespace", () => {
  assert.equal(validNickname("  Nuvora   Chat "), "Nuvora Chat");
  assert.equal(validNickname("x"), null);
  assert.equal(validNickname("a".repeat(33)), null);
  assert.equal(validNickname("Nuvora\nChat"), null);
});

test("group names are normalized and limited to 2–48 safe characters", () => {
  assert.equal(validGroupName("  Nuvora   friends "), "Nuvora friends");
  assert.equal(validGroupName("x"), null);
  assert.equal(validGroupName("x".repeat(49)), null);
  assert.equal(validGroupName("Nuvora\nfriends"), null);
});

test("message validation rejects empty and oversized messages", () => {
  assert.equal(validMessage("  hello  "), "hello");
  assert.equal(validMessage("  "), null);
  assert.equal(validMessage("a".repeat(2001)), null);
});

test("user ids must be UUIDs", () => {
  assert.equal(validUserId("123e4567-e89b-42d3-a456-426614174000"), true);
  assert.equal(validUserId("../adminxtream"), false);
});

test("usernames start with four letters, contain a number, and normalize to lowercase", () => {
  assert.equal(normalizeUsername("  Nuvora_7 "), "nuvora_7");
  assert.equal(normalizeUsername("nuvora"), null);
  assert.equal(normalizeUsername("nuvorachat"), null);
  assert.equal(normalizeUsername("123nuvora"), null);
  assert.equal(normalizeUsername("noo7"), null);
  assert.equal(normalizeUsername("nuvora name7"), null);
});

test("reports require a useful description and enforce a size limit", () => {
  assert.equal(validReport("  Please review this behavior.  "), "Please review this behavior.");
  assert.equal(validReport("short"), null);
  assert.equal(validReport("x".repeat(2001)), null);
});

test("passwords require 6–128 characters and at least one special character", () => {
  assert.equal(validPassword("secure-chat-pass7"), "secure-chat-pass7");
  assert.equal(validPassword("abcde!"), "abcde!");
  assert.equal(validPassword("short7"), null);
  assert.equal(validPassword("lettersOnlyPassword"), null);
  assert.equal(validPassword("a".repeat(129)), null);
});

test("recovery email validation normalizes valid email addresses", () => {
  assert.equal(normalizeEmail("  Nuvora@Example.com "), "nuvora@example.com");
  assert.equal(normalizeEmail("invalid"), null);
});

test("phone numbers normalize to international E.164 form", () => {
  assert.equal(normalizePhoneNumber("+256 (700) 123-456"), "+256700123456");
  assert.equal(normalizePhoneNumber("0700123456"), null);
  assert.equal(normalizePhoneNumber("+01234567"), null);
  assert.equal(normalizePhoneNumber("+1234567"), null);
});

test("recovery codes must contain exactly four digits", () => {
  assert.equal(validResetCode("0042"), true);
  assert.equal(validResetCode("42"), false);
  assert.equal(validResetCode("12345"), false);
  assert.equal(validResetCode("1a23"), false);
});

test("native encrypted envelope validation rejects plaintext and malformed fields", () => {
  const envelope = {
    version: 1,
    algorithm: "RSA-OAEP-256+A256GCM",
    key: "A".repeat(342),
    iv: "A".repeat(16),
    ciphertext: "A".repeat(24),
    sender_signature: "A".repeat(342),
  };
  assert.equal(validNativeEnvelope(envelope), true);
  assert.equal(validNativeEnvelope({ ...envelope, algorithm: "plaintext" }), false);
  assert.equal(validNativeEnvelope({ ...envelope, iv: "short" }), false);
  assert.equal(validNativeEnvelope({ ...envelope, ciphertext: "contains spaces " }), false);
  assert.equal(validNativeEnvelope("message text"), false);
});

test("native group envelope validation requires unique members and matching group context", () => {
  const groupId = "8d147d4e-6593-4c0d-944d-415579cc3f10";
  const recipientId = "e2acdcb3-bf64-46cb-9b49-e2a2de9a0957";
  const envelope = {
    version: 1,
    algorithm: "RSA-OAEP-256+A256GCM",
    context_id: groupId,
    key: "A".repeat(342),
    iv: "A".repeat(16),
    ciphertext: "A".repeat(24),
    sender_signature: "A".repeat(342),
  };
  assert.equal(validNativeGroupEnvelopes(groupId, [{ recipientId, envelope }]), true);
  assert.equal(
    validNativeGroupEnvelopes(groupId, [
      { recipientId, envelope },
      { recipientId, envelope },
    ]),
    false,
  );
  assert.equal(
    validNativeGroupEnvelopes(groupId, [{
      recipientId,
      envelope: { ...envelope, context_id: "a5e69d5d-78c4-4e77-8f08-6b7457ef33e8" },
    }]),
    false,
  );
});

test("native public key validation enforces bounded base64 data", () => {
  assert.equal(validNativePublicKey("A".repeat(392)), true);
  assert.equal(validNativePublicKey("short"), false);
  assert.equal(validNativePublicKey("A".repeat(300) + "!"), false);
  assert.equal(validNativePublicKey("A".repeat(4097)), false);
});
