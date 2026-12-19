const CHANNEL_KINDS = new Set(["general", "humanitarian", "private"]);

function validateChannel(input) {
  if (!input || typeof input !== "object" || Array.isArray(input)) {
    return { ok: false, error: "بيانات القناة غير صحيحة." };
  }

  const code = String(input.code ?? "").trim();
  const name = String(input.name ?? "").trim();
  const kind = String(input.kind ?? "general").trim();
  const visibility = String(input.visibility ?? (kind === "private" ? "private" : "public")).trim();

  if (!/^\d{3}$/.test(code)) {
    return { ok: false, error: "رقم القناة يجب أن يتكون من ثلاثة أرقام." };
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

module.exports = { validateChannel };
