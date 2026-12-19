const test = require("node:test");
const assert = require("node:assert/strict");
const { validPassword, normalizeAnswer } = require("./account-auth");

test("numbered-account passwords accept only 4 to 10 digits", () => {
  assert.equal(validPassword("1234"), true);
  assert.equal(validPassword("301211"), true);
  assert.equal(validPassword("1234567890"), true);
  assert.equal(validPassword("123"), false);
  assert.equal(validPassword("12345678901"), false);
  assert.equal(validPassword("12ab"), false);
});

test("secret answers are trimmed, Unicode-normalized, and case-insensitive", () => {
  assert.equal(normalizeAnswer("  مُحَمَّد  "), normalizeAnswer("مُحَمَّد"));
  assert.equal(normalizeAnswer("  Sana'a "), "sana'a");
});
