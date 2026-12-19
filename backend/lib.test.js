const test = require("node:test");
const assert = require("node:assert/strict");
const { validateChannel } = require("./lib");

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
