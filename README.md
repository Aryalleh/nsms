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

> پیام‌های ارسالی خط API فقط روی همان گوشی ذخیره می‌شوند.

### دریافت پیامک روی خط API

وب‌سرویس نواتل فقط ارسال دارد. پیامک‌های دریافتی از همان درخواستی خوانده می‌شوند که صفحه «گزارش دریافت» پنل
`cp.navatel.ir` می‌فرستد (`POST /api/v2/job/inbounds`) و به توکن ورود پنل (`accessToken`) نیاز دارد که منقضی می‌شود.
دو راه هست:

**۱. سرویس nsms-inbox (پیشنهادی)** — [`server/nsms-inbox`](server/nsms-inbox): یک سرویس کوچک پایتون (بدون وابستگی)
که نام کاربری و رمز پنل روی سرور می‌ماند؛ هر وقت توکن نبود، نزدیک انقضا بود یا رد شد، با
`POST /api/v2/nlogin` توکن تازه می‌گیرد. گوشی فقط کلید سرویس (`APP_KEY`) را می‌داند.

نصب یا به‌روزرسانی با یک دستور: بخش [نصب سرور](#نصب-سرور-با-یک-دستور).


در تنظیمات اپ، «آدرس سرویس» (مثلاً `https://eu-1.mfadem.ir/nsms`) و «کلید سرویس» را وارد کنید؛
یا یک نسخه شخصی بسازید که این‌ها از قبل داخلش باشد (فایل `android/assets/config.js` ساخته می‌شود و در مخزن نمی‌آید):

```bash
NSMS_SVC_URL=https://your-host/nsms NSMS_SVC_KEY=... NSMS_SRC=98xxxxxxxxxx ./android/build.sh
```

> نسخه شخصی کلید سرویس را دارد؛ آن را منتشر نکنید. `dist/nsms.apk` بدون کلید ساخته می‌شود.

**۲. بدون سرویس:** مقدار کوکی `accessToken` را از مرورگر (DevTools ← Application ← Cookies) در فیلد «توکن پنل» بگذارید؛
وقتی منقضی شد باید دوباره کپی شود.

وقتی اپ باز است هر ۲۰ ثانیه پیامک‌های جدید دریافت می‌شوند (بار اول ۳۰ روز گذشته) و در گفتگوی همان شماره با برچسب API
نمایش داده می‌شوند. اگر «شماره فرستنده» تنظیم شده باشد، فقط پیامک‌های همان خط نمایش داده می‌شوند.

**پس‌زمینه و اعلان:** با گزینه «دریافت در پس‌زمینه و اعلان» (پیش‌فرض روشن) اپ حتی وقتی بسته است هر ۱۵ دقیقه
(کمترین فاصله‌ای که اندروید برای کارهای دوره‌ای اجازه می‌دهد) پیامک‌های جدید را می‌گیرد و برای هر فرستنده اعلان نشان می‌دهد؛
با لمس اعلان همان گفتگو باز می‌شود. بعد از روشن شدن دوباره گوشی هم ادامه پیدا می‌کند. در حالت صرفه‌جویی باتری
اندروید ممکن است این فاصله را بیشتر کند؛ برای دقت بیشتر، بهینه‌سازی باتری را برای اپ خاموش کنید.

این API رسمی نیست و ممکن است با تغییر پنل از کار بیفتد.

### گوشی دیگر (ارسال و دریافت با سیم‌کارت‌های گوشی دوم)

اپ را روی هر دو گوشی نصب کنید. در تنظیمات، بخش «گوشی دیگر»: روی گوشی سیم‌کارت‌دار «اشتراک» و روی گوشی دوم
«استفاده» را روشن کنید. راه اتصال:

- **مستقیم:** بدون سرور؛ هر دو گوشی روی یک وای‌فای یا هات‌اسپات (پورت 47821 روی TCP و UDP). رمزنگاری AES-256-GCM با کد اتصال.
- **سرور:** از هر جا، از راه `nsms-inbox` با همان `APP_KEY`. متن پیامک‌ها `GW_KEEP_DAYS` روز (پیش‌فرض ۷) در `gateway.db` می‌ماند.
- **خودکار:** اول مستقیم، بعد سرور. هر پیامک شناسه دارد و میزبان شناسه تکراری را دوباره ارسال نمی‌کند.

فقط پیامک‌های بعد از روشن شدن اشتراک منتقل می‌شوند. پیامکی که گوشی میزبان نگیرد لغو می‌شود و دیر ارسال نمی‌شود.
هر کسی که `APP_KEY` را داشته باشد می‌تواند با سیم‌کارت‌های اشتراکی پیامک بفرستد و بخواند.

```bash
curl https://your-host/nsms/gw/devices  -H "Authorization: Bearer $APP_KEY" -d '{}'
curl https://your-host/nsms/gw/send     -H "Authorization: Bearer $APP_KEY" \
     -d '{"device":"<id>","sub":1,"dest":"09121234567","text":"سلام","wait":20}'
curl https://your-host/nsms/gw/messages -H "Authorization: Bearer $APP_KEY" -d '{"device":"<id>","after":0}'
```

### نصب سرور با یک دستور

روی یک لینوکس دارای systemd و پایتون ۳٫۸ به بالا:

```bash
curl -fsSL https://raw.githubusercontent.com/aryalleh/nsms/api-inbox/install.sh | sudo bash
```

تا وقتی مخزن خصوصی است، یک توکن GitHub با دسترسی خواندن همین مخزن لازم است:

```bash
read -rsp 'GitHub token: ' GITHUB_TOKEN; export GITHUB_TOKEN
curl -fsSL -H "Authorization: Bearer $GITHUB_TOKEN" \
  https://raw.githubusercontent.com/aryalleh/nsms/api-inbox/install.sh | sudo --preserve-env=GITHUB_TOKEN bash
```

- کلید اپ (`APP_KEY`) و رمز مدیر (`ADMIN_PASSWORD`) خودکار ساخته و در `/etc/nsms-inbox.env` نوشته می‌شوند.
- نام کاربری نواتل را می‌پرسد؛ با Enter رد کنید تا سرور فقط برای «گوشی دیگر» کار کند.
- HTTPS با Caddy روی سرور تازه: `| sudo bash -s -- --domain sms.example.com`. اگر وب‌سرور دیگری باشد، فقط تنظیم لازم را چاپ می‌کند.
- اجرای دوباره = به‌روزرسانی؛ تنظیمات و داده‌ها می‌مانند و اگر نسخه تازه بالا نیاید، نسخه قبلی برمی‌گردد.
- حذف: `| sudo bash -s -- --uninstall`

### پنل مدیریت

`https://your-host/nsms/admin` با `ADMIN_PASSWORD`: وضعیت گوشی‌ها و نواتل، جستجوی پیامک‌ها، ارسال، پیامک‌های خط API،
و ساخت یا باطل کردن کلید جدا برای هر گوشی. اگر `ADMIN_PASSWORD` خالی باشد پنل خاموش است.
این پنل متن پیامک‌ها، از جمله رمزهای یک‌بارمصرف، را نشان می‌دهد؛ فقط با HTTPS استفاده کنید و رمزش را به کسی ندهید.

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
