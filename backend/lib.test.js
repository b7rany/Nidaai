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

test("rejects channel codes that are not exactly three digits", () => {
  assert.equal(validateChannel({ code: "24", name: "فريق", kind: "general" }).ok, false);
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

test("allows an administrator to change a channel to another three-digit code", () => {
  const result = validateChannelUpdate({ code: "456" });
  assert.equal(result.ok, true);
  assert.deepEqual(result.value, { code: "456" });
});

test("rejects an invalid channel code during update", () => {
  assert.equal(validateChannelUpdate({ code: "45" }).ok, false);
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
