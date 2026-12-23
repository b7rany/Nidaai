const test = require("node:test");
const assert = require("node:assert/strict");
const { validateChannel, validateChannelUpdate } = require("./lib");

test("accepts a valid three-digit public humanitarian channel", () => {
  const result = validateChannel({
    code: "245",
    name: "الإسعاف",
    kind: "humanitarian",
    visibility: "public"
  });
  assert.equal(result.ok, true);
  assert.equal(result.value.code, "245");
});

test("accepts the single-digit public room code 1", () => {
  const result = validateChannel({ code: "1", name: "الغرفة العامة", kind: "general" });
  assert.equal(result.ok, true);
  assert.equal(result.value.code, "1");
});

test("rejects channel codes outside one to three digits", () => {
  assert.equal(validateChannel({ code: "1234", name: "فريق", kind: "general" }).ok, false);
  assert.equal(validateChannel({ code: "24A", name: "فريق", kind: "general" }).ok, false);
});

test("private channels cannot be listed as public", () => {
  const result = validateChannel({
    code: "333",
    name: "قناة خاصة",
    kind: "private",
    visibility: "public"
  });
  assert.equal(result.ok, false);
});

test("allows an administrator to change a channel code to 1", () => {
  const result = validateChannelUpdate({ code: "1" });
  assert.equal(result.ok, true);
  assert.deepEqual(result.value, { code: "1" });
});

test("allows an administrator to change a channel to another three-digit code", () => {
  const result = validateChannelUpdate({ code: "456" });
  assert.equal(result.ok, true);
  assert.deepEqual(result.value, { code: "456" });
});

test("rejects an invalid channel code during update", () => {
  assert.equal(validateChannelUpdate({ code: "1234" }).ok, false);
  assert.equal(validateChannelUpdate({ code: "4A6" }).ok, false);
});

test("rejects malformed updates and unsupported fields", () => {
  assert.equal(validateChannelUpdate(null).ok, false);
  assert.equal(validateChannelUpdate({ is_active: "false" }).ok, false);
  assert.equal(validateChannelUpdate({ code: "123", visibility: "public" }).ok, false);
});

test("accepts a combined name, code, and active-state update", () => {
  const result = validateChannelUpdate({ code: "789", name: "فريق الإنقاذ", is_active: false });
  assert.equal(result.ok, true);
  assert.deepEqual(result.value, { code: "789", name: "فريق الإنقاذ", is_active: false });
});

test("maps legacy public room codes 101 and 102 to canonical room 1", () => {
  const { canonicalPublicRoomCode } = require("./lib");
  assert.equal(canonicalPublicRoomCode("102"), "1");
  assert.equal(canonicalPublicRoomCode("101"), "1");
  assert.equal(canonicalPublicRoomCode("1"), "1");
  assert.equal(canonicalPublicRoomCode("245"), "245");
});
