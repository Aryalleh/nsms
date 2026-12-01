// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
// Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
// اپ ساده ارسال پیامک با وب‌سرویس نواتل — بدون وابستگی خارجی (Node.js 18+)
const http = require('http');
const fs = require('fs');
const path = require('path');

// ---------- بارگذاری .env ----------
(function loadEnv() {
  const envPath = path.join(__dirname, '.env');
  if (!fs.existsSync(envPath)) return;
  for (const line of fs.readFileSync(envPath, 'utf8').split(/\r?\n/)) {
    const m = line.match(/^\s*([A-Za-z_][A-Za-z0-9_]*)\s*=\s*(.*?)\s*$/);
    if (!m || line.trim().startsWith('#')) continue;
    let val = m[2].replace(/^(['"])(.*)\1$/, '$2');
    if (process.env[m[1]] === undefined) process.env[m[1]] = val;
  }
})();

const PORT = Number(process.env.PORT) || 3000;
const API_URL = process.env.NAVAPHONE_API_URL || 'https://navaphone.com/sms/api/v2/send/pattern';
const API_KEY = process.env.NAVAPHONE_API_KEY || '';
const AUTH_PREFIX = (process.env.AUTH_PREFIX || '').trim();
const DEFAULT_SRC_PHONE = process.env.DEFAULT_SRC_PHONE || '';

// کدهای پاسخ طبق مستند نواتل
const CODES = {
  200: 'موفق',
  1000: 'گیرنده‌ای وجود ندارد یا همه‌ی گیرنده‌ها مسدود شده‌اند',
  1001: 'موجودی کافی نیست',
  1002: 'شماره مقصد معتبر نیست',
  1003: 'فرمت فایل اشتباه است',
  1005: 'تعداد درخواست‌ها برای این شماره از سقف مجاز در ساعت بیشتر شده (اسپم OTP)',
  1006: 'قبلاً برای این شماره‌ی مقصد کد OTP ارسال شده',
  1007: 'قالب وجود ندارد',
  500: 'خطای سرور',
};

// فرمت‌های مجاز شماره مقصد: 98xxxxxxxxxx ، 09xxxxxxxxx ، 9xxxxxxxxx
const PHONE_RE = /^(98\d{10}|09\d{9}|9\d{9})$/;

// تبدیل ارقام فارسی/عربی به انگلیسی و حذف فاصله و خط تیره
function normalizeDigits(s) {
  return String(s ?? '')
    .replace(/[۰-۹]/g, (d) => '۰۱۲۳۴۵۶۷۸۹'.indexOf(d))
    .replace(/[٠-٩]/g, (d) => '٠١٢٣٤٥٦٧٨٩'.indexOf(d))
    .replace(/[\s\-()+]/g, '');
}

function sendJson(res, status, obj) {
  res.writeHead(status, { 'Content-Type': 'application/json; charset=utf-8' });
  res.end(JSON.stringify(obj));
}

function readBody(req, limit = 100 * 1024) {
  return new Promise((resolve, reject) => {
    let data = '';
    req.on('data', (chunk) => {
      data += chunk;
      if (data.length > limit) {
        reject(new Error('بدنه درخواست بیش از حد بزرگ است'));
        req.destroy();
      }
    });
    req.on('end', () => resolve(data));
    req.on('error', reject);
  });
}

// ارسال یک پیامک به یک شماره
async function sendOne({ src_phone, subject, template_id, phone, parameters }) {
  const payload = { src_phone, template_id, phone };
  if (subject) payload.subject = subject;
  if (parameters.length) payload.parameters = parameters;

  try {
    const r = await fetch(API_URL, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Accept: 'application/json',
        Authorization: AUTH_PREFIX ? `${AUTH_PREFIX} ${API_KEY}` : API_KEY,
      },
      body: JSON.stringify(payload),
      signal: AbortSignal.timeout(20000),
    });
    const text = await r.text();
    let body;
    try { body = JSON.parse(text); } catch { body = { message: text }; }
    const code = Number(body.status ?? body.code ?? r.status);
    return {
      phone,
      ok: code === 200,
      code,
      message: body.message || CODES[code] || `کد ناشناخته (HTTP ${r.status})`,
      meaning: CODES[code] || null,
    };
  } catch (err) {
    return { phone, ok: false, code: null, message: `خطا در اتصال به سرویس: ${err.message}` };
  }
}

async function handleSend(req, res) {
  if (!API_KEY) {
    return sendJson(res, 500, { error: 'کلید API تنظیم نشده است. فایل .env را بسازید (از روی .env.example).' });
  }

  let input;
  try {
    input = JSON.parse(await readBody(req));
  } catch {
    return sendJson(res, 400, { error: 'بدنه درخواست JSON معتبر نیست' });
  }

  const src_phone = normalizeDigits(input.src_phone || DEFAULT_SRC_PHONE);
  const subject = String(input.subject || '').trim();
  const template_id = Number(normalizeDigits(input.template_id));
  const phones = [...new Set(
    String(input.phones || '')
      .split(/[\n,،;]+/)
      .map(normalizeDigits)
      .filter(Boolean)
  )];
  const parameters = (Array.isArray(input.parameters) ? input.parameters : [])
    .map((p) => ({
      name: String(p?.name || '').trim().replace(/^#|#$/g, ''),
      value: String(p?.value ?? ''),
    }))
    .filter((p) => p.name);

  const errors = [];
  if (!src_phone) errors.push('شماره مبدا الزامی است');
  if (!Number.isInteger(template_id) || template_id <= 0) errors.push('شناسه قالب باید یک عدد صحیح مثبت باشد');
  if (!phones.length) errors.push('حداقل یک شماره مقصد وارد کنید');
  if (phones.length > 100) errors.push('حداکثر ۱۰۰ شماره در هر بار ارسال مجاز است');
  const bad = phones.filter((p) => !PHONE_RE.test(p));
  if (bad.length) errors.push(`شماره(های) نامعتبر: ${bad.join('، ')}`);
  if (errors.length) return sendJson(res, 400, { error: errors.join(' — ') });

  const results = [];
  for (const phone of phones) {
    results.push(await sendOne({ src_phone, subject, template_id, phone, parameters }));
  }
  const success = results.filter((r) => r.ok).length;
  console.log(`[send] template=${template_id} total=${results.length} ok=${success}`);
  sendJson(res, 200, { total: results.length, success, failed: results.length - success, results });
}

const server = http.createServer(async (req, res) => {
  const url = new URL(req.url, 'http://localhost');
  try {
    if (req.method === 'POST' && url.pathname === '/api/send') return await handleSend(req, res);
    if (req.method === 'GET' && url.pathname === '/api/config') {
      return sendJson(res, 200, { defaultSrcPhone: DEFAULT_SRC_PHONE, hasApiKey: Boolean(API_KEY) });
    }
    if (req.method === 'GET' && (url.pathname === '/' || url.pathname === '/index.html')) {
      res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8' });
      return fs.createReadStream(path.join(__dirname, 'public', 'index.html')).pipe(res);
    }
    sendJson(res, 404, { error: 'یافت نشد' });
  } catch (err) {
    console.error(err);
    sendJson(res, 500, { error: 'خطای داخلی سرور' });
  }
});

server.listen(PORT, () => {
  console.log(`اپ پیامک روی http://localhost:${PORT} اجرا شد`);
  if (!API_KEY) console.warn('هشدار: NAVAPHONE_API_KEY تنظیم نشده است.');
});
