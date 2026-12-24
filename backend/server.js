import express from "express";
import { randomUUID } from "node:crypto";
import path from "node:path";
import os from "node:os";
import fs from "node:fs/promises";
import { useMultiFileAuthState, makeWASocket, DisconnectReason } from "@whiskeysockets/baileys";

const app = express();
app.disable("x-powered-by");
app.use(express.json({ limit: "16kb" }));

const PORT = Number(process.env.PORT || 3000);
const API_KEY = process.env.USER_API_KEY;
const sessions = new Map();
const attempts = new Map();
const authRoot = path.join(os.tmpdir(), "user-wa-sessions");

if (!API_KEY || API_KEY.length < 32) {
  console.error("USER_API_KEY must be configured with at least 32 characters.");
  process.exit(1);
}

function authorized(req, res, next) {
  const supplied = req.get("x-user-api-key") || "";
  if (supplied.length !== API_KEY.length || supplied !== API_KEY) {
    return res.status(401).json({ error: "unauthorized" });
  }
  next();
}

function normalizePhone(value) {
  return String(value || "").replace(/[^0-9]/g, "");
}

function rateLimit(phone) {
  const now = Date.now();
  const old = attempts.get(phone) || [];
  const recent = old.filter(t => now - t < 60 * 60 * 1000);
  if (recent.length >= 3) return false;
  recent.push(now);
  attempts.set(phone, recent);
  return true;
}

app.get("/health", (_req, res) => {
  res.json({ ok: true, service: "USER backend", time: new Date().toISOString() });
});

app.get("/pair", authorized, async (req, res) => {
  const phone = normalizePhone(req.query.phone);
  if (phone.length < 8 || phone.length > 15) {
    return res.status(400).json({ error: "أدخل رقمًا دوليًا صحيحًا مع مفتاح الدولة." });
  }
  if (!rateLimit(phone)) {
    return res.status(429).json({ error: "تم تجاوز الحد المؤقت لطلبات الربط لهذا الرقم." });
  }

  try {
    let entry = sessions.get(phone);
    if (!entry) {
      const folder = path.join(authRoot, phone);
      await fs.mkdir(folder, { recursive: true });
      const { state, saveCreds } = await useMultiFileAuthState(folder);
      const sock = makeWASocket({
        auth: state,
        printQRInTerminal: false,
        browser: ["USER", "Chrome", "1.0"],
        logger: { level: "silent", child() { return this; }, trace() {}, debug() {}, info() {}, warn() {}, error() {}, fatal() {} }
      });
      sock.ev.on("creds.update", saveCreds);
      entry = { sock, createdAt: Date.now() };
      sessions.set(phone, entry);
      sock.ev.on("connection.update", update => {
        if (update.connection === "close") {
          const code = update.lastDisconnect?.error?.output?.statusCode;
          if (code === DisconnectReason.loggedOut) {
            sessions.delete(phone);
          }
        }
      });
    }

    const code = await entry.sock.requestPairingCode(phone);
    return res.json({ code: String(code).match(/.{1,4}/g)?.join("-") || String(code) });
  } catch (error) {
    console.error("Pair request failed:", error?.message || "unknown error");
    sessions.delete(phone);
    return res.status(502).json({ error: "تعذر إنشاء كود الربط حاليًا. حاول لاحقًا." });
  }
});

app.get("/check", authorized, (_req, res) => {
  return res.status(501).json({
    error: "فحص توفر أسماء واتساب غير مدعوم عبر واجهة عامة موثوقة؛ لم يتم إجراء فحص أو تخمين النتيجة."
  });
});

app.listen(PORT, "0.0.0.0", () => {
  console.log(`USER backend listening on ${PORT}`);
});
