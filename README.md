# اپ ساده ارسال پیامک (نواتل)

یک اپ وب کوچک برای ارسال پیامک با **قالب شخصی‌سازی‌شده** از طریق وب‌سرویس نواتل
(`POST https://navaphone.com/sms/api/v2/send/pattern`).

- بدون هیچ وابستگی خارجی؛ فقط Node.js نسخه ۱۸ یا بالاتر
- کلید API فقط روی سرور نگه داشته می‌شود و به مرورگر نمی‌رسد
- ارسال به یک یا چند شماره (هر شماره در یک خط)
- تعریف متغیرهای قالب (`#name#` ← `name`)
- اعتبارسنجی شماره‌ها (`09xxxxxxxxx`، `9xxxxxxxxx`، `98xxxxxxxxxx`) و تبدیل ارقام فارسی
- نمایش نتیجه هر شماره همراه با معنی کد پاسخ نواتل

## راه‌اندازی

```bash
cp .env.example .env      # سپس NAVAPHONE_API_KEY را در .env بنویسید
npm start                 # یا: node server.js
```

سپس آدرس <http://localhost:3000> را باز کنید.

## تنظیمات (.env)

| متغیر | توضیح |
|---|---|
| `NAVAPHONE_API_KEY` | کلید API پنل (الزامی) — در هدر `Authorization` ارسال می‌شود |
| `AUTH_PREFIX` | پیشوند کلید در هدر، مثلاً `Bearer` (پیش‌فرض: بدون پیشوند) |
| `DEFAULT_SRC_PHONE` | شماره مبدا پیش‌فرض فرم |
| `PORT` | پورت سرور (پیش‌فرض ۳۰۰۰) |
| `NAVAPHONE_API_URL` | آدرس وب‌سرویس (برای تست؛ معمولاً لازم نیست) |

## API داخلی

`POST /api/send`

```json
{
  "src_phone": "982182800000",
  "template_id": 9999,
  "subject": "موضوع",
  "phones": "09121234567\n09351234567",
  "parameters": [{ "name": "name", "value": "علی" }]
}
```

پاسخ:

```json
{ "total": 2, "success": 2, "failed": 0,
  "results": [{ "phone": "09121234567", "ok": true, "code": 200, "message": "موفق" }] }
```

## کدهای پاسخ نواتل

| کد | معنی |
|---|---|
| 200 | موفق |
| 1000 | گیرنده‌ای وجود ندارد یا همه گیرنده‌ها مسدود شده‌اند |
| 1001 | موجودی کافی نیست |
| 1002 | شماره مقصد معتبر نیست |
| 1003 | فرمت فایل اشتباه است |
| 1005 | تعداد درخواست‌ها برای این شماره از سقف ساعتی بیشتر شده |
| 1006 | قبلاً برای این شماره کد OTP ارسال شده |
| 1007 | قالب وجود ندارد |
| 500 | خطای سرور |

## اپ اندروید «پیام‌ها» (APK)

فایل نصبی آماده: [`dist/nsms.apk`](dist/nsms.apk) (اندروید ۵ به بالا)

یک اپ پیامک شخصی شبیه اپ پیامک گوشی که سه خط را با هم مدیریت می‌کند:
**سیم‌کارت ۱**، **سیم‌کارت ۲** و **خط API نواتل**.

- پیامک‌های دریافتی و ارسالی هر دو سیم‌کارت از پایگاه پیامک گوشی خوانده و زنده به‌روز می‌شوند
- همه پیام‌های یک شماره، از هر خطی، در یک گفتگو با برچسب خط (۱، ۲، API) نمایش داده می‌شوند
- انتخاب خط ارسال در هر گفتگو؛ پاسخ پیش‌فرض با همان سیم‌کارتی که پیام از آن آمده
- فیلتر گفتگوها بر اساس خط، و انتخاب خط پیش‌فرض در تنظیمات

- لیست گفتگوها با جستجو، آواتار، پیش‌نویس و وضعیت آخرین پیام
- صفحه گفتگو با حباب‌های پیام، تفکیک روز، وضعیت ارسال (در حال ارسال / ارسال شد / ناموفق) و ارسال دوباره
- شمارنده نویسه و تعداد پیامک (فارسی ۷۰، لاتین ۱۶۰)
- گفتگوی جدید با وارد کردن شماره یا انتخاب از مخاطبین گوشی
- لمس طولانی برای کپی، حذف و ارسال دوباره
- حالت روشن و تاریک خودکار، فونت وزیرمتن

### راه‌اندازی قالب در پنل

وب‌سرویس نواتل فقط با «قالب» پیامک می‌فرستد. برای ارسال متن آزاد، در پنل نواتل (بخش ویژه برنامه‌نویسان)
یک قالب بسازید که کل متنش فقط `#text#` باشد. سپس در تنظیمات اپ این موارد را وارد کنید:
کلید API، شماره فرستنده، شناسه همان قالب و نام متغیر (`text`).

> وب‌سرویس نواتل فقط ارسال دارد، پس روی خط API پیامک دریافتی نمایش داده نمی‌شود.
> پیام‌های خط API فقط روی همان گوشی ذخیره می‌شوند.

### دسترسی‌ها

اپ برای سیم‌کارت‌ها اجازه «پیامک» (خواندن و ارسال) و «تلفن» (شناسایی سیم‌کارت‌ها) می‌خواهد.
در اندروید ۱۳ به بالا اگر این گزینه‌ها برای اپی که خارج از Play نصب شده غیرفعال بود:
اطلاعات برنامه ← منوی ⋮ ← «اجازه تنظیمات محدودشده»، سپس دوباره اجازه دهید.

اپ پیامک اصلی گوشی همچنان اپ پیش‌فرض می‌ماند و اعلان پیامک‌های جدید را نشان می‌دهد؛ حذف پیامک‌های
سیم‌کارت هم فقط از همان اپ ممکن است. MMS پشتیبانی نمی‌شود.

### ساخت دوباره APK (بدون Gradle و Android Studio)

```bash
sudo apt-get install -y openjdk-17-jdk aapt dalvik-exchange zipalign apksigner android-sdk-platform-23
./android/build.sh        # خروجی: android/build/nsms.apk
```

رابط کاربری در `android/assets` (HTML/CSS/JS) و پل ارتباطی با اندروید در
`android/src/ir/nsms/app/MainActivity.java` است.

> `android/nsms.keystore` یک کلید امضای آزمایشی با رمز `nsms1234` است تا نسخه‌های بعدی
> روی نسخه قبلی نصب شوند. برای انتشار عمومی کلید اختصاصی بسازید.

## License

This project is **source-available**, not open source.

Licensed under the [PolyForm Noncommercial License 1.0.0](./LICENSE).

### You may
- Read, study, and modify the code
- Use it for personal projects, learning, and hobby use
- Use it for non-commercial research and education

### You may NOT (without a commercial license)
- Use it in or for a business, company, startup, or any for-profit activity
- Use it in a product or service that is sold, subscribed to, or monetized
- Use it internally at a company, even if you don't sell it
- Offer it as a hosted service (SaaS) or resell/redistribute it commercially

This applies to companies, organizations, contractors, and universities
when the use is commercial or part of a paid or sponsored commercial project.

### Commercial licensing
Need to use this commercially? Contact me for a commercial license via my
GitHub profile: https://github.com/Aryalleh

Unlicensed commercial use is a copyright violation, and I reserve the right
to enforce my rights.

Copyright (c) 2026 Aryalleh. All rights reserved except as granted above.
