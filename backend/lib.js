const CHANNEL_KINDS = new Set(["general", "humanitarian", "private"]);

function validateChannel(input) {
  if (!input || typeof input !== "object" || Array.isArray(input)) {
    return { ok: false, error: "بيانات القناة غير صحيحة." };
  }

  const code = String(input.code ?? "").trim();
  const name = String(input.name ?? "").trim();
  const kind = String(input.kind ?? "general").trim();
  const visibility = String(input.visibility ?? (kind === "private" ? "private" : "public")).trim();

  if (!/^[0-9]{1,3}$/.test(code)) {
    return { ok: false, error: "رقم القناة يجب أن يتكون من رقم إلى ثلاثة أرقام." };
  }
  if (name.length < 2 || name.length > 60) {
    return { ok: false, error: "اسم القناة يجب أن يكون بين حرفين و60 حرفاً." };
  }
  if (!CHANNEL_KINDS.has(kind)) {
    return { ok: false, error: "نوع القناة غير مدعوم." };
  }
  if (!["public", "private"].includes(visibility)) {
    return { ok: false, error: "مستوى ظهور القناة غير صحيح." };
  }
  if (kind === "private" && visibility !== "private") {
    return { ok: false, error: "القناة الخاصة يجب أن تكون مخفية عن القائمة العامة." };
  }

  return { ok: true, value: { code, name, kind, visibility } };
}

function validateChannelUpdate(input) {
  if (!input || typeof input !== "object" || Array.isArray(input)) {
    return { ok: false, error: "بيانات التحديث غير صحيحة." };
  }
  const allowed = {};
  const keys = Object.keys(input);
  if (!keys.length || keys.some(key => !["code", "name", "is_active"].includes(key))) {
    return { ok: false, error: "التحديث يحتوي حقولاً غير مدعومة." };
  }
  if (Object.hasOwn(input, "code")) {
    const code = String(input.code ?? "").trim();
    if (!/^[0-9]{1,3}$/.test(code)) {
      return { ok: false, error: "رقم القناة يجب أن يتكون من رقم إلى ثلاثة أرقام." };
    }
    allowed.code = code;
  }
  if (Object.hasOwn(input, "name")) {
    if (typeof input.name !== "string" || input.name.trim().length < 2 || input.name.trim().length > 60) {
      return { ok: false, error: "اسم القناة يجب أن يكون بين حرفين و60 حرفاً." };
    }
    allowed.name = input.name.trim();
  }
  if (Object.hasOwn(input, "is_active")) {
    if (typeof input.is_active !== "boolean") {
      return { ok: false, error: "حالة القناة يجب أن تكون true أو false." };
    }
    allowed.is_active = input.is_active;
  }
  return { ok: true, value: allowed };
}

function canonicalPublicRoomCode(input) {
  const code = String(input ?? "").trim();
  return code === "101" || code === "102" ? "1" : code;
}

module.exports = { validateChannel, validateChannelUpdate, canonicalPublicRoomCode };
