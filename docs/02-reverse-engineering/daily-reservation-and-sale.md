# 🍽️ مهندسی معکوس «خرید روزفروش» (`Reservation/DailyReservation.aspx`)

این مستند تحلیل کامل فنی، جریان درخواست‌ها و پاسخ‌ها، ساختار DOM، ماشین حالت ردیف‌ها، پروتکل AJAX UpdatePanel (فرمت Delta)، قوانین زمانی و اعتبار، خروج از صفحه، ملاحظات حریم خصوصی و الگوریتم پیشنهادی پیاده‌سازی برای صفحه‌ی **«خرید روزفروش»** (`/Reservation/DailyReservation.aspx` در زیرمنوی `menuIdx=1` «رزرو و خرید غذا») در سامانه تغذیه کالینان دانشگاه علوم پزشکی بیرجند (`jeton.bums.ac.ir`) را تشریح می‌کند.

> **مبنای مستندات و برچسب‌های اطمینان:**  
> داده‌های این سند بر پایه **یک ضبط واقعی مرورگر Chrome 158 روی اندروید با رمزگشایی TLS (ابزار PCAPdroid)** در تاریخ **۱۴۰۵/۰۹/۱۵ (یکشنبه، ۲۰۲۶-۱۲-۰۶)** از ساعت **۱۲:۵۸ تا ۱۳:۰۰ به وقت تهران** و **یک عکس DOM (Blink MHTML)** در ساعت **۱۲:۵۸:۴۲** (حالت قفل، پیش از آغاز بازه‌ی ناهار) تهیه شده‌اند. ورود به سامانه، خروج و لغو غذای هفتگی میانی خارج از دامنه‌ی تحلیل این سند هستند و تنها برای دقت ترتیب زمانی و تغییر اعتبار ذکر شده‌اند.  
>
> **پاک‌سازی حریم خصوصی:** نام دانشجو، شماره‌ی شناسایی، مقادیر واقعی اعتبار (با حفظ اختلاف واقعی ۳۶۰٬۰۰۰ ریال)، نام و شناسه‌ی غذا (`10001`/`10002`/`10003`، «غذای نمونه ۱/۲/۳»)، نام سلف («سلف نمونه»)، کوکی‌ها و مقادیر `__VIEWSTATE` در این سند و تمامی پیوست‌ها ماسک شده‌اند (فقط طول واقعی ViewState حفظ شده است). فایل‌های خام ضبط (pcapng و MHTML) حاوی داده‌های حساس شخصی هستند و نباید وارد مخزن شوند.
> - **`[اندازه‌گیری]`**: به‌طور مستقیم در ضبط شبکه یا DOM/MHTML مشاهده شده است.
> - **`[استنباط]`**: از داده‌های مشاهده‌شده نتیجه‌گیری شده است.
> - **`[تأییدنشده]`**: در ضبط فعلی آزمایش نشده و نیازمند بررسی روی حساب/سناریوی واقعی است.

**فیکسچرهای پاک‌سازی‌شده‌ی مرتبط در [`docs/05-samples-and-fixtures/`](../05-samples-and-fixtures/README.md):**
- [`DailyReservation_page_sanitized.html`](../05-samples-and-fixtures/DailyReservation_page_sanitized.html): HTML اصلی پاسخ سرور برای `GET /Reservation/DailyReservation.aspx` (حالت قفل، پیش از آغاز بازه‌ی ناهار، ViewState با طول `8748`).
- [`DailyReservation_goto_locked_delta_sanitized.txt`](../05-samples-and-fixtures/DailyReservation_goto_locked_delta_sanitized.txt): پاسخ Delta عملیات «انتخاب تاریخ» (`imgbtnGoToDate`) در حالت قفل (همه‌ی ردیف‌ها `aspNetDisabled`، بدون toast).
- [`DailyReservation_goto_unlocked_delta_sanitized.txt`](../05-samples-and-fixtures/DailyReservation_goto_unlocked_delta_sanitized.txt): پاسخ Delta عملیات «انتخاب تاریخ» هنگام باز شدن ردیف ناهار (`ctl03` فعال، ViewState `8620`، رکورد `__LASTFOCUS`).
- [`DailyReservation_save_success_delta_sanitized.txt`](../05-samples-and-fixtures/DailyReservation_save_success_delta_sanitized.txt): پاسخ Delta عملیات «ذخیره / خرید» (`btnSave`) با پیام موفق `toastify('success', ...)`، به‌روزرسانی آنی مبلغ خرید و اعتبار، و ViewState `8832`.
- [`DailyReservation_flow_sanitized.txt`](../05-samples-and-fixtures/DailyReservation_flow_sanitized.txt): جدول زمانی کامل، هدرهای مشترک و بدنه‌ی درخواست‌های ضبط‌شده (شامل `GET`، انتخاب تاریخ، خرید و خروج).

---

## ۱. جایگاه «خرید روزفروش» در سامانه و خلاصه‌ی یافته‌های کلیدی

### زیرمنوهای گروه «رزرو و خرید غذا» (`menuIdx=1`)
در نوار منوی دائمی `#accordion` تمامی صفحات Master سامانه، گروه **«رزرو و خرید غذا»** دارای سه صفحه‌ی مجزا است `[اندازه‌گیری]`:

| عنوان زیرمنو | مسیر نسبی | وضعیت مهندسی معکوس و پیاده‌سازی |
|---|---|---|
| **رزرو و خرید هفتگی غذا** | `../Reservation/Reservation.aspx` | تحلیل و در کلاینت پیاده‌سازی شده ([پروتکل رزرو هفتگی](./meal-reservation-api.md)) `[اندازه‌گیری]` |
| **فیش فراموشی** | `../Reservation/ForgotReceipt.aspx` | در ضبط‌های فعلی پوشش داده نشده است `[تأییدنشده]` |
| **خرید روزفروش** | `../Reservation/DailyReservation.aspx` | در این سند تحلیل شده؛ **هنوز در کلاینت پیاده‌سازی نشده است** `[اندازه‌گیری]` |

### خلاصه‌ی یافته‌های کلیدی
1. **ساختار تک‌روزه با سه ردیف ثابت:** برخلاف `Reservation.aspx` که جدول ۷ روزه برای یک وعده نشان می‌دهد، صفحه‌ی روزفروش برای **یک تاریخ** (پیش‌فرض: امروز) سه ردیف ثابت در جدول `#cphMain_grdDailyReservation` دارد: `ctl02` (صبحانه)، `ctl03` (ناهار) و `ctl04` (شام). `[اندازه‌گیری]`
2. **محدودیت بازه‌ی زمانی هر وعده (مبتنی بر ساعت سرور):** خرید روزفروش فقط در بازه‌ی زمانی مجاز هر وعده (اعلام‌شده در `#cphMain_messageBoxValue`: صبحانه `19:30:00–23:00:00`، ناهار `13:00:00–14:20:00`، شام `17:30:00–20:20:00`) فعال می‌شود. خارج از بازه (یا برای وعده‌ای که غذایی عرضه نشده)، ردیف قفل (`disabled` و آیکن `lock24.png` «غیرفعال») است و تنها با زدن «انتخاب تاریخ» وضعیت تازه‌سازی می‌شود. `[اندازه‌گیری]`
3. **دو رویداد AJAX در قالب Delta:** عملیات **انتخاب تاریخ / تازه‌سازی (`imgbtnGoToDate`)** با بدنه‌ی ۱۹ فیلدی و **ذخیره / خرید (`btnSave`)** با بدنه‌ی ۲۰ فیلدی به‌صورت `POST` ناهمگام به `UpdatePanel1` ارسال می‌شوند. کد پاسخ همیشه `200` (`text/plain; charset=utf-8`) است و نتیجه‌ی خرید از `scriptStartupBlock` (`toastify(...)`) استخراج می‌شود. `[اندازه‌گیری]`
4. **باز شدن ردیف بر اساس ساعت سرور:** در ضبط زنده، بازه‌ی ناهار (`13:00:00`) در ساعت سرور `09:30:03 GMT` (`13:00:03` تهران) هنوز قفل بود و اولین پاسخ باز در `09:30:23 GMT` (`13:00:23` تهران) دریافت شد. کاربر ۲۳ بار پیاپی «انتخاب تاریخ» زد که همگی پاسخ یکسان قفل (`20002` بایت) برگرداندند. `[اندازه‌گیری]`
5. **خرید در یک درخواست `btnSave`:** هنگام باز بودن ردیف ناهار (`ctl03`)، تنها `chkReserve=on` برای همان ردیف همراه با مقادیر سلف/غذا/تعداد ارسال شد و بلافاصله `toastify('success', 'خرید روزفروش با موفقیت انجام شد', 'عملیات موفق!', ...)` دریافت گردید. `[اندازه‌گیری]`
6. **به‌روزرسانی آنی پنل بدون تله‌ی برچسب کهنه:** بلافاصله در همان پاسخ Delta خرید (`btnSave`)، ردیف به حالت قفل و خریده‌شده (`checked`+`disabled`، مبلغ خرید `360000`، آیکن `lockAcceptGreen24.png` «رزرو شده، خورده نشده، غیرفعال») درمی‌آید و `#cphMain_lblCreditValue` همان لحظه به اندازه‌ی قیمت غذا کاهش می‌یابد؛ برخلاف `FoodBasketSale.aspx` نیازی به بارگذاری مجدد نیست. `[اندازه‌گیری]`
7. **نبود `__EVENTVALIDATION` و پذیرش ViewState تکراری در تازه‌سازی:** صفحه فاقد `__EVENTVALIDATION` است و ارسال ۲۳ باره‌ی همان `__VIEWSTATE` اولیه (`8748` کاراکتر) در درخواست‌های «انتخاب تاریخ» بدون خطا پذیرفته شد؛ بااین‌حال هنگام خرید باید از `__VIEWSTATE` به‌دست‌آمده از آخرین Delta (`8620` کاراکتر) استفاده شود. `[اندازه‌گیری]`
8. **پذیرش خرید با اعتبار منفی:** در این حساب اعتبار قبل از خرید منفی بود (`500,000- ریال` با `-` انتهایی) و خرید `360,000` ریالی با موفقیت ثبت شد (`860,000- ریال`)؛ یعنی سامانه اجازه بدهکاری تا سقف نامشخص را می‌دهد. `[اندازه‌گیری]`
9. **فرمت قیمت و نیم‌پرس در گزینه‌های غذا:** قیمت درون متن `<option>` کنترل `drpFood` به‌صورت `360000 ریال` (**بدون ویرگول جداکننده‌ی هزارگان**) می‌آید و گزینه‌ی نیم‌پرس با `style="color:#ff0000"`، برچسب `(نیم پرس)` و قیمت نصف متمایز می‌شود. `[اندازه‌گیری]`

---

## ۲. جریان زمانی درخواست‌ها و پاسخ‌ها در ضبط واقعی `[اندازه‌گیری]`

*(ساعت‌ها به وقت تهران هستند؛ زمان سرور بر اساس هدر `Date` پاسخ + `03:30` محاسبه شده است. کوکی نشست در تمام جریان یکی بود، ولی اتصال HTTP/2 از stream `18` در ساعت `13:00:04` به stream `42` در ساعت `13:00:22` جابه‌جا شد.)*

| ساعت (تهران) | درخواست | پاسخ و اندازه | توضیح |
|---|---|---|---|
| `۱۲:۵۸:۰۹` | `GET /Reservation/DailyReservation.aspx` | `302` → `/Login.aspx` | نشست وجود نداشت؛ ورود با کپچا در `۱۲:۵۸:۲۸` (`302 → /Master/Default.aspx`) |
| `۱۲:۵۸:۳۲` | `GET /Reservation/DailyReservation.aspx` | `200 OK` HTML (`۳۳۰۲۶` بایت) | فرم اولیه، همه‌ی ردیف‌ها قفل، `__VIEWSTATE` `8748` کاراکتر (فیکسچر `page_sanitized`) |
| `۱۲:۵۸:۴۲` | *(عکس DOM — Blink MHTML)* | — | تأیید حالت قفل اولیه: ۴ آیکن `lock24`، همه‌ی چک‌باکس‌ها و منوها `disabled` |
| `۱۲:۵۸:۴۷` تا `۱۳:۰۰:۰۴` | `POST` Ajax «انتخاب تاریخ» (۱۹ فیلد) × ۲۳ بار | `200 OK` Delta (`۲۰۰۰۲` بایت) | همگی با `VS=8748`؛ پاسخ آخر در `09:30:03 GMT` (`۱۳:۰۰:۰۳`) هنوز قفل (`goto_locked`) |
| `۱۲:۵۹:۲۲` و `۱۲:۵۹:۲۸` | `GET`/`POST /Reservation/Reservation.aspx` | `200 OK` *(خارج از دامنه)* | کاربر یک غذای هفتگی را لغو کرد؛ اعتبار نمونه از `860,000-` به `500,000-` رسید (`+۳۶۰٬۰۰۰`) |
| `۱۲:۵۹:۳۰` | `GET /Reservation/DailyReservation.aspx` | `200 OK` | بازخوانی صفحه؛ هنوز قفل |
| `۱۳:۰۰:۲۲` | `POST` Ajax «انتخاب تاریخ» (۱۹ فیلد، `۱۰۱۲۳` بایت) | `200 OK` Delta (`۱۹۵۶۸` بایت) | **ناهار باز شد** (`09:30:23 GMT`)؛ `VS` جدید `8620` و رکورد `__LASTFOCUS` (`goto_unlocked`) |
| `۱۳:۰۰:۲۶` | `POST` Ajax **«ذخیره»** (`btnSave`، ۲۰ فیلد، `۱۰۰۷۶` بایت) | `200 OK` Delta (`۲۰۳۴۱` بایت) + toast | خرید ناهار ثبت شد؛ ردیف قفل و `360000`؛ اعتبار `860,000-`؛ `VS=8832` (`save_success`) |
| `۱۳:۰۰:۴۳` | `POST /Reservation/DailyReservation.aspx` [خروج] | `302` → `/Login.aspx` | POST معمولی با `ctl00$logout`، `۹۵۱۴` بایت و `VS=8832` |

---

## ۳. دسترسی به صفحه، مشخصات HTTP و پوسته‌ی Master `[اندازه‌گیری]`

- **درخواست:** `GET https://jeton.bums.ac.ir/Reservation/DailyReservation.aspx` با کوکی‌های نشست (`ASP.NET_SessionId` و غیره).
- **پاسخ با نشست معتبر:** `200 OK`، `Content-Type: text/html; charset=utf-8`، `Cache-Control: private,no-store`.
- **پاسخ بدون نشست معتبر:** `302 Found` با `Location: /Login.aspx`. مشابه سایر صفحات Master، پاسخ `302` حاوی بدنه‌ی HTML است که باید **نادیده گرفته شود و خوانده نشود** (فقط کد وضعیت و `Location` بررسی شود).
- **فرم و فیلدهای مخفی ASP.NET:**
  - تگ فرم: `<form method="post" action="./DailyReservation.aspx" id="MainForm">`
  - فیلدهای مخفی اولیه: `__EVENTTARGET=""`، `__EVENTARGUMENT=""`، `__VIEWSTATE` (`8748` کاراکتر)، `__VIEWSTATEGENERATOR="75B13D2C"`، `__VIEWSTATEENCRYPTED=""`.
  - **بدون `__EVENTVALIDATION`:** در HTML این صفحه فیلد `__EVENTVALIDATION` وجود ندارد (در فرم‌ساز عمومی در صورت وجود باید ارسال شود).
- **پیکربندی `ScriptManager` و پیشرفت AJAX:**
  ```javascript
  Sys.WebForms.PageRequestManager._initialize(
      'ctl00$ScriptManager', 'MainForm',
      ['tctl00$UpdatePanel1', 'UpdatePanel1'], [], [], 400, 'ctl00'
  );
  ```
  زمان انتظار آسنکرون `400` ثانیه و `#PageUpdateProgress` دارای `displayAfter: 500` میلی‌ثانیه است.
- **اجزای مشترک پوسته‌ی Master:** دکمه‌ی خروج `#logout` (`javascript:__doPostBack('ctl00$logout','')`)، `#lblTodayDate`، نوار کناری (`UserControls/UserImage.ashx`، `#divUsername`، `#lblIdNumber`، `#lblCredit`، `#lblCafeteriaCredit`، منوی `#accordion`) و فوتر (`Label1`: `Last Update: 25/11/1402` و `#lblVersion`: `Version : 8.9.78.1`).
- **دروازه‌های پیشین سامانه:** رفتار ریدایرکت [پیام خوانده‌نشده](./unread-messages-and-menu-lock.md) یا [نظرسنجی اجباری](./mandatory-survey-and-gate.md) هنگام فراخوانی مستقیم `GET /Reservation/DailyReservation.aspx` در این ضبط بررسی نشد؛ همانند `Reservation.aspx` احتمال اعمال `302` وجود دارد. `[تأییدنشده]`

---

## ۴. ساختار DOM، کنترل‌های فرم و ماشین حالت ردیف‌ها `[اندازه‌گیری]`

### کنترل‌های سراسری داخل `#UpdatePanel1`
| شناسه HTML | نام فیلد (`name`) | نقش و مشخصات |
|---|---|---|
| `#cphMain_titleBox` | — | با `style="display: none;"` مخفی است؛ `#cphMain_titleBoxValue` حاوی نام و شماره‌ی شناسایی دانشجو |
| `#cphMain_messageBoxValue` | — | منبع رسمی بازه‌های زمانی روزفروش: `صبحانه: 19:30:00 الی 23:00:00        ناهار: 13:00:00 الی 14:20:00        شام: 17:30:00 الی 20:20:00` (باید به‌صورت پویا پارس شود و ثابت فرض نشود) |
| `#cphMain_alertBox` | — | با `style="display:none;"` مخفی؛ متن خطا/هشدار احتمالی در `#cphMain_alertBoxValue` (در این ضبط همیشه خالی بود) |
| `#cphMain_txtDate` | `ctl00$cphMain$txtDate` | تاریخ جلالی (`required`) با datepicker جلالی jQuery؛ regex: `((0[1-9]\|[12][0-9]\|3[01])[- /.](0[1-9]\|1[012])[- /.](1)\d\d\d\|(1)\d\d\d[- /.](0[1-9]\|1[012])[- /.](0[1-9]\|[12][0-9]\|3[01]))`؛ مقدار پیش‌فرض تاریخ امروز (`1405/09/15`) |
| `#cphMain_imgbtnGoToDate` | `ctl00$cphMain$imgbtnGoToDate` | `<input type="image">` ۳۳×۳۳ پیکسل («انتخاب تاریخ») برای تازه‌سازی/بارگذاری تاریخ |
| `#cphMain_lblTodayDate` | — | نمایش متنی تاریخ انتخاب‌شده (مثلاً `یکشنبه 1405/09/15`) |
| `#cphMain_lblCreditValue` | — | اعتبار نمایشی: `اعتبار شما: 860,000- ریال` (علامت `-` در انتهای عدد یعنی منفی) |
| `#cphMain_btnSave` | `ctl00$cphMain$btnSave` | `<input type="submit" value="ذخیره" />` |

### ساختار جدول `#cphMain_grdDailyReservation`
جدول دارای سرستون `tr.HeaderStyle` با ۸ ستون (`رزرو`، `وعده غذایی`، `سلف`، `غذا`، `تعداد`، `کالری`، `مبلغ خرید`، `وضعیت`) و دقیقاً **سه ردیف ثابت** است:
- **`ctl02`** (`N = 0`): **صبحانه**
- **`ctl03`** (`N = 1`): **ناهار**
- **`ctl04`** (`N = 2`): **شام**

| ستون | شناسه و نام کنترل (`<row>` = `ctl02`/`ctl03`/`ctl04`, `N` = `0`/`1`/`2`) | ویژگی‌ها و مقادیر مشاهده‌شده |
|---|---|---|
| **۰ (رزرو)** | `#cphMain_grdDailyReservation_chkReserve_N` / `ctl00$cphMain$grdDailyReservation$<row>$chkReserve` | چک‌باکس انتخاب خرید؛ فقط وقتی ردیف باز و تیک‌خورده باشد مقدار `on` در AJAX ارسال می‌شود |
| **۱ (وعده غذایی)** | `span#cphMain_grdDailyReservation_lblFoodType_N` | متن: `صبحانه` / `ناهار` / `شام` |
| **۲ (سلف)** | `#cphMain_grdDailyReservation_drpSelf_N` / `...$drpSelf` | دارای `onchange="setTimeout('__doPostBack(...)')"`؛ مقدار `-1` با متن `-` یعنی بدون عرضه؛ در نمونه مقدار واقعی `1` («سلف نمونه») |
| **۳ (غذا)** | `#cphMain_grdDailyReservation_drpFood_N` / `...$drpFood` | دارای `onchange` autopostback؛ گزینه‌ها با `value=<id>` و متن `نام قیمت ریال` (بدون ویرگول). گزینه‌ی نیم‌پرس دارای `style="color:#ff0000"` و عبارت `(نیم پرس)`. مقدار `-1` یعنی بدون عرضه |
| **۴ (تعداد)** | `#cphMain_grdDailyReservation_drpFoodCount_N` / `...$drpFoodCount` | دارای `onchange` autopostback؛ در نمونه `1` برای ناهار و `0` برای وعده‌های بدون عرضه |
| **۵ (کالری)** | `span#cphMain_grdDailyReservation_lblCalorie_N` | در ضبط همگی `0` بودند |
| **۶ (مبلغ خرید)** | `span#cphMain_grdDailyReservation_lblBuyAmount_N` | پیش از خرید `0`؛ پس از خرید موفق برابر قیمت غذای خریده‌شده (مثلاً `360000`) |
| **۷ (وضعیت)** | `img#cphMain_grdDailyReservation_imgStaus_N` *(توجه: املای سرور `imgStaus` بدون `t` دوم است)* | در حالت قفل: `lock24.png`؛ در حالت باز: **سلول خالی**؛ در حالت خریده‌شده: `lockAcceptGreen24.png` |

> **نکته‌ی `onchange` Autopostback:** هر سه منوی `drpSelf`، `drpFood` و `drpFoodCount` رویداد `onchange` دارند؛ اما در ضبط زنده کاربر منوها را تغییر نداد و رفتار پاسخ autopostback آن‌ها هنوز آزمایش نشده است `[تأییدنشده]`.

### ۴-الف) ماشین حالت هر ردیف `[اندازه‌گیری]`

```text
  [خارج از بازه یا بدون عرضه]              [داخل بازه + دارای غذای عرضه‌شده]             [پس از btnSave موفق]
  ┌─────────────────────────┐  imgbtnGoToDate  ┌──────────────────────────┐   btnSave    ┌──────────────────────────┐
  │       قفل (Locked)      │ ───────────────> │        باز (Open)        │ ───────────> │   خریده‌شده (Purchased)   │
  │ tr.aspNetDisabled       │   (ساعت سرور)    │ <tr> بدون class          │ (chkReserve) │ tr.aspNetDisabled        │
  │ chk: disabled           │                  │ chk: enabled, unchecked  │              │ chk: checked + disabled  │
  │ selects: disabled       │                  │ selects: enabled         │              │ selects: disabled        │
  │ img: lock24 ("غیرفعال") │                  │ ستون وضعیت: خالی         │              │ img: lockAcceptGreen24   │
  │ lblBuyAmount: 0         │                  │ lblBuyAmount: 0          │              │ lblBuyAmount: <price>    │
  └─────────────────────────┘                  └──────────────────────────┘              └──────────────────────────┘
```

| حالت | کلاس و استایل `<tr>` | چک‌باکس `chkReserve` | منوهای `drpSelf`/`drpFood`/`drpFoodCount` | ستون وضعیت (`imgStaus_N`) و `lblBuyAmount_N` |
|---|---|---|---|---|
| **قفل (`Locked`)** | `class="aspNetDisabled"` و `style="background-color:#F2F2F2;"` | `disabled="disabled"` | `disabled="disabled"` و `background:#f2f2f2;` | `../Images/Icon/lock24.png` (`title="غیرفعال"`)، مبلغ `0` |
| **باز (`Open`)** | بدون `class` و بدون رنگ خاکستری | فعال و بدون تیک | فعال (بدون `disabled`) | **سلول `<td>` خالی** (بدون تگ `<img>`)، مبلغ `0` |
| **خریده‌شده (`Purchased`)** | `class="aspNetDisabled"` و `style="background-color:#F2F2F2;"` | `checked="checked"` و `disabled="disabled"` | `disabled="disabled"` و `background:#f2f2f2;` | `../Images/Icon/lockAcceptGreen24.png` (`title="رزرو شده، خورده نشده، غیرفعال"`)، مبلغ `360000` |

> **معیار تشخیص «قابل خرید»:** ردیف‌هایی که هیچ غذایی برایشان عرضه نشده (`drpFood` تنها گزینه‌ی `-1` با متن `-` دارد، مانند صبحانه و شام در این ضبط) همیشه قفل می‌مانند. کلاینت باید وضعیت قابل‌خرید را از **نداشتن صفت `disabled` روی `chkReserve`** (و نبود `aspNetDisabled`) تشخیص دهد، نه صرفاً از مقایسه با ساعت گوشی. `[اندازه‌گیری]`

---

## ۵. پروتکل AJAX UpdatePanel و فرمت Delta `[اندازه‌گیری]`

### هدرهای مشترک درخواست‌ها و پاسخ‌های AJAX
```http
POST https://jeton.bums.ac.ir/Reservation/DailyReservation.aspx HTTP/2
Content-Type: application/x-www-form-urlencoded; charset=UTF-8
X-MicrosoftAjax: Delta=true
X-Requested-With: XMLHttpRequest
Cache-Control: no-cache
Accept: */*
Origin: https://jeton.bums.ac.ir
Referer: https://jeton.bums.ac.ir/Reservation/DailyReservation.aspx
Cookie: <کوکی نشست>
```
- پاسخ سرور همیشه با کد `200 OK`، `Content-Type: text/plain; charset=utf-8` و `Cache-Control: private,no-store` در قالب استاندارد Microsoft Ajax Delta (`طول|نوع|شناسه|محتوا|`) بازمی‌گردد؛ **طول بر حسب تعداد کاراکتر (نه بایت)** است ([جزئیات پارسر Delta](./viewstate-delta-ajax.md)).
- فریم‌های مشترک Delta شامل `updatePanel|UpdatePanel1|...`، `hiddenField` برای `__EVENTTARGET`، `__EVENTARGUMENT`، `__VIEWSTATE`، `__VIEWSTATEGENERATOR` (`75B13D2C`)، `__VIEWSTATEENCRYPTED` (و در حالت باز همچنین `0|hiddenField|__LASTFOCUS||`)، و رکوردهای متادیتای `updatePanelIDs` (`tctl00$UpdatePanel1,UpdatePanel1`)، `panelsToRefreshIDs` (`ctl00$UpdatePanel1,UpdatePanel1`)، `asyncPostBackTimeout` (`400`) و `formAction` (`./DailyReservation.aspx`) هستند.
- *(یادداشت فیکسچر: به‌دلیل ماسک‌کردن نام غذاها و سلف، طول بخش `updatePanel` در فیکسچرهای پاک‌سازی‌شده برابر با `10434`، `10108` و `10490` کاراکتر است که با طول واقعی `10493`، `10167` و `10549` در ضبط خام متناظر بوده و توسط پارسر Delta به‌درستی خوانده می‌شوند.)*

### الف) درخواست «انتخاب تاریخ» (`imgbtnGoToDate`) — ۱۹ فیلد
```text
ctl00$ScriptManager=ctl00$UpdatePanel1|ctl00$cphMain$imgbtnGoToDate
ctl00$cphMain$txtDate=1405/09/15
ctl00$cphMain$grdDailyReservation$ctl02$drpSelf=-1
ctl00$cphMain$grdDailyReservation$ctl02$drpFood=-1
ctl00$cphMain$grdDailyReservation$ctl02$drpFoodCount=0
ctl00$cphMain$grdDailyReservation$ctl03$drpSelf=1
ctl00$cphMain$grdDailyReservation$ctl03$drpFood=10001
ctl00$cphMain$grdDailyReservation$ctl03$drpFoodCount=1
ctl00$cphMain$grdDailyReservation$ctl04$drpSelf=-1
ctl00$cphMain$grdDailyReservation$ctl04$drpFood=-1
ctl00$cphMain$grdDailyReservation$ctl04$drpFoodCount=0
__EVENTTARGET=
__EVENTARGUMENT=
__VIEWSTATE=<توکن فعلی؛ ۸۷۴۸ کاراکتر از GET>
__VIEWSTATEGENERATOR=75B13D2C
__VIEWSTATEENCRYPTED=
__ASYNCPOST=true
ctl00$cphMain$imgbtnGoToDate.x=18
ctl00$cphMain$imgbtnGoToDate.y=12
```
- **ارسال کنترل‌های `disabled` در AJAX:** برخلاف ارسال عادی فرم (مانند خروج)، کتابخانه‌ی AJAX مایکروسافت **مقادیر تمام منوهای `drpSelf`، `drpFood` و `drpFoodCount` حتی در حالت `disabled` را ارسال می‌کند**، اما چک‌باکس‌های بی‌علامت ارسال نمی‌شوند.
- **مختصات `.x` و `.y`:** دکمه‌ی تصویری ۳۳×۳۳ است؛ در ۲۴ درخواست ضبط‌شده، `.x` بین `۰` تا `۳۰` و `.y` بین `۶` تا `۳۱` متغیر بود و سرور حساسیتی نشان نداد (ضرورت ارسال آن‌ها `[تأییدنشده]` است، پس همیشه همراه با مختصات معتبر ارسال کنید).
- **ترتیب فیلدها:** در تکرار اول `__EVENTTARGET` پیش از `txtDate` آمده بود و در درخواست‌های دیگر پس از ردیف‌ها؛ ترتیب برای سرور اهمیتی نداشت. حجم بدنه حدود `۱۰۱۲۳` تا `۱۰۱۵۰` بایت بود.
- **پاسخ حالت قفل (`20002` بایت):** `VS` بدون تغییر (`8748`)، بدون `__LASTFOCUS` و بدون toast.
- **پاسخ حالت باز (`19568` بایت):** ردیف `ctl03` باز، **`__LASTFOCUS=""` اضافه شده** و `VS` جدید **`8620`** کاراکتر است.

### ب) درخواست «ذخیره / خرید» (`btnSave`) — ۲۰ فیلد (`10076` بایت)
```text
ctl00$ScriptManager=ctl00$UpdatePanel1|ctl00$cphMain$btnSave
ctl00$cphMain$txtDate=1405/09/15
ctl00$cphMain$grdDailyReservation$ctl02$drpSelf=-1
ctl00$cphMain$grdDailyReservation$ctl02$drpFood=-1
ctl00$cphMain$grdDailyReservation$ctl02$drpFoodCount=0
ctl00$cphMain$grdDailyReservation$ctl03$chkReserve=on
ctl00$cphMain$grdDailyReservation$ctl03$drpSelf=1
ctl00$cphMain$grdDailyReservation$ctl03$drpFood=10001
ctl00$cphMain$grdDailyReservation$ctl03$drpFoodCount=1
ctl00$cphMain$grdDailyReservation$ctl04$drpSelf=-1
ctl00$cphMain$grdDailyReservation$ctl04$drpFood=-1
ctl00$cphMain$grdDailyReservation$ctl04$drpFoodCount=0
__EVENTTARGET=
__EVENTARGUMENT=
__VIEWSTATE=<از پاسخ Delta باز شدن؛ ۸۶۲۰ کاراکتر>
__VIEWSTATEGENERATOR=75B13D2C
__LASTFOCUS=
__VIEWSTATEENCRYPTED=
__ASYNCPOST=true
ctl00$cphMain$btnSave=ذخیره
```
- تنها برای ردیف خریده‌شده (`ctl03`) فیلد `chkReserve=on` اضافه شده است (ارسال چند ردیف هم‌زمان تست نشده `[تأییدنشده]`).
- فیلد `__LASTFOCUS=` بین `__VIEWSTATEGENERATOR` و `__VIEWSTATEENCRYPTED` قرار دارد (بازتاب رکورد `hiddenField|__LASTFOCUS` در پاسخ Delta قبلی). ضرورت وجود آن در صورت حضور در Delta آزمایش نشده است `[تأییدنشده]`.
- فقط `ctl00$cphMain$btnSave=ذخیره` به‌عنوان دکمه‌ی عامل فرستاده می‌شود و `.x`/`.y` در بدنه نیستند.
- **پاسخ موفق (`20341` بایت):** `VS` جدید **`8832`**، ردیف `ctl03` در حالت خریده‌شده (`lblBuyAmount_1=360000`، `lockAcceptGreen24.png`)، اعتبار به‌روزشده (`860,000- ریال`) و بلاک `scriptStartupBlock|ScriptContentNoTags` شامل:
  ```javascript
  toastify('success', 'خرید روزفروش با موفقیت انجام شد', 'عملیات موفق!', 'toast-bottom-right', 'true');
  ```

### ج) زنجیره‌ی ViewState

```text
[GET DailyReservation.aspx] ──> VS = 8748 (حالت قفل)
        │
        ├──> POST انتخاب تاریخ ×۲۳ (ارسال VS = 8748) ──> پاسخ قفل: VS = 8748 (سرور تکرار را پذیرفت)
        │
        └──> POST انتخاب تاریخ #24 (ارسال VS = 8748) ──> پاسخ باز: VS = 8620 + __LASTFOCUS
                                                                │
                                                                ▼
                                                    POST ذخیره (ارسال VS = 8620) ──> پاسخ موفق: VS = 8832
                                                                                            │
                                                                                            ▼
                                                                                POST خروج (ارسال VS = 8832)
```
همواره آخرین `hiddenField`های پاسخ Delta (`__VIEWSTATE` و در صورت وجود `__LASTFOCUS`) برای درخواست بعدی نگه‌داری شوند و `__VIEWSTATEGENERATOR` از صفحه خوانده شود (`75B13D2C`، متفاوت از `3ED98A75` در `Reservation.aspx`).

---

## ۶. قوانین زمانی، قیمت و اعتبار

- **مرجعیت ساعت سرور:** هرچند متن بالای صفحه بازه‌ی ناهار را `13:00:00` اعلام کرده بود، ساعت `13:00:03` به وقت سرور (`09:30:03 GMT`) هنوز قفل بود و باز شدن بین `09:30:03` تا `09:30:23 GMT` رخ داد. کلاینت نباید با اتکا به ساعت محلی گوشی، صفحه‌ی خرید را بدون استعلام باز فرض کند؛ بلکه پس از رسیدن زمان بازه باید با `imgbtnGoToDate` وضعیت واقعی ردیف را از سرور بخواند. `[اندازه‌گیری]`
- **رفتار پایان بازه و تکمیل ظرفیت:** رفتار سرور پس از اتمام بازه‌ی مجاز (`14:20:00`) یا تمام شدن ظرفیت غذا در ضبط مشاهده نشد. `[تأییدنشده]`
- **اعتبار منفی (بدهکاری مجاز با سقف پویا):** کاربر پیش از خرید دارای اعتبار منفی (`500,000- ریال`) بود و خرید `360,000` ریالی با موفقیت انجام شد و اعتبار در پاسخ همان لحظه به `860,000- ریال` کاهش یافت. ازاین‌رو سامانه بدهی حساب را تا یک سقف سروری (که در سمت سرور اعمال می‌شود و ممکن است تغییر کند) می‌پذیرد و **کلاینت نباید صرفاً به دلیل منفی بودن مانده یا مانده‌ی پس از خرید، ارسال درخواست را مسدود کند**؛ بلکه باید هشدار اطلاع‌رسانی غیرمسدودکننده نمایش دهد و داوری نهایی سقف بدهی را به سرور بسپارد. `[اندازه‌گیری]` برای مجاز بودن اعتبار منفی / `[تأییدنشده]` برای مقدار دقیق و پیام خطای سقف بدهی.
- **قیمت کامل و نیم‌پرس:** قیمت کامل در نمونه `360000 ریال` و نیم‌پرس `180000 ریال` (همراه با `style="color:#ff0000"` و عبارت `(نیم پرس)`) بود. خرید غذای کامل دقیقاً `360000` ریال از اعتبار کسر کرد؛ خرید نیم‌پرس در ضبط آزمایش نشد. `[اندازه‌گیری]` برای کسر غذای کامل / `[تأییدنشده]` برای نیم‌پرس.

---

## ۷. وضعیت فعلی و الگوریتم پیشنهادی پیاده‌سازی در کلاینت اندروید

> **وضعیت فعلی در کد برنامه:** در نسخه‌ی فعلی کلاینت اندروید، صفحه‌ی **«خرید روزفروش» (`DailyReservation.aspx`) هنوز پیاده‌سازی نشده است** (جزئیات زیر مرجع طراحی آتی است). در عین حال، منطق مشترک نمایش اعتبار منفی و غذای رایگان در `ReservationHtmlParser.formatRials` و `ReservationHtmlParser.formatCredit` هم‌اکنون در کلاینت اصلاح و تفکیک شده است تا اعتبار منفی به‌جای «رایگان» با برچسب «بدهکار» نمایش داده شود.

### مدل‌های داده‌ی پیشنهادی
```kotlin
enum class DailySaleMeal(val rowIndex: Int, val controlPrefix: String) {
    BREAKFAST(0, "ctl02"),
    LUNCH(1, "ctl03"),
    DINNER(2, "ctl04")
}

enum class DailySaleRowStatus { LOCKED, OPEN, PURCHASED }

data class DailySaleFoodOption(
    val id: String,
    val name: String,
    val priceRials: Long,
    val isHalfPortion: Boolean
)

data class DailySaleRow(
    val meal: DailySaleMeal,
    val status: DailySaleRowStatus,
    val selfOptions: List<Pair<String, String>>,
    val foodOptions: List<DailySaleFoodOption>,
    val countOptions: List<String>,
    val selectedSelfId: String,
    val selectedFoodId: String,
    val selectedCount: String,
    val calorie: Int,
    val buyAmountRials: Long,
    val statusTitle: String?
)

data class DailySaleWindow(
    val meal: DailySaleMeal,
    val startTime: String, // HH:mm:ss
    val endTime: String    // HH:mm:ss
)

data class DailySaleState(
    val dateJalali: String,
    val todayLabel: String,
    val creditRialsSigned: Long,
    val rows: List<DailySaleRow>,
    val windows: List<DailySaleWindow>,
    val alertMessage: String?,
    val viewState: String,
    val viewStateGenerator: String,
    val lastFocusPresent: Boolean
)
```

### گام‌های الگوریتم کلاینت
1. **باز کردن صفحه (`GET`):** دریافت `/Reservation/DailyReservation.aspx`؛ در صورت `302 → /Login.aspx` اعلام انقضای نشست (بدون خواندن بدنه) و در صورت ریدایرکت به پیام/نظرسنجی، ارجاع به جریان‌های مربوطه. در پاسخ `200`، استخراج `__VIEWSTATE`، `__VIEWSTATEGENERATOR` (`75B13D2C`)، تاریخ پیش‌فرض و ثبت در `LastPageSnapshot` برای [خروج پویا](./server-logout-flow.md).
2. **پارس اولیه و Delta:** استخراج بازه‌ها از `#cphMain_messageBoxValue`، `#cphMain_alertBoxValue`، اعتبار از `#cphMain_lblCreditValue` و وضعیت سه ردیف `ctl02`/`ctl03`/`ctl04` از `#cphMain_grdDailyReservation`.
   - **پارس اعتبار منفی:** رشته‌ی `اعتبار شما: 860,000- ریال` با حذف کاما و انتقال `-` انتهایی به ابتدای عدد برابر `-860000L` پارس شود. در UI با `ReservationHtmlParser.formatCredit` به‌صورت `۸۶۰٬۰۰۰ ریال بدهکار` نمایش یابد.
   - **پارس گزینه‌های غذا:** استخراج قیمت از متن `<option>` با `\d[\d,]*\s*ریال` و تشخیص نیم‌پرس از `style="color:#ff0000"` یا `(نیم پرس)`.
3. **تازه‌سازی وضعیت (`imgbtnGoToDate`):** ارسال `POST` الف (۱۹ فیلد شامل منوهای `disabled` سه ردیف و آخرین `__VIEWSTATE`)؛ اگر کاربر یا فرآیند کنترل‌شده منتظر باز شدن بازه است، فاصله‌ی منطقی بین درخواست‌ها رعایت شود (بدون حلقه‌ی سریع برای جلوگیری از فشار روی سرور). `[استنباط]`
4. **خرید (`btnSave`):** تنها وقتی ردیف `OPEN` است و **صرفاً پس از تأیید صریح کاربر** (نمایش نام غذا، سلف، تعداد، مبلغ خرید و مانده‌ی اعتبار پس از خرید همراه با هشدار بدهکاری در صورت منفی شدن). ارسال `POST` ب (۲۰ فیلد با `chkReserve=on` فقط برای ردیف هدف، `__VIEWSTATE` آخرین Delta و در صورت حضور در Delta قبلی، `__LASTFOCUS=`).
5. **پردازش نتیجه‌ی خرید:** استخراج `toastify(...)` از `scriptStartupBlock`؛ در صورت `success` همان پنل بازگشتی را پارس کرده و وضعیت `PURCHASED`، مبلغ خرید و اعتبار جدید را به‌روز کنید و آخرین `__VIEWSTATE` را نگه دارید.
6. **مدیریت خطا و Timeout:** اگر `toastify('error', ...)` یا `#cphMain_alertBoxValue` پر بود، متن را به کاربر نشان دهید. اگر پاسخ بدون toast بود و ردیف هنوز باز ماند یا Delta خراب بود، ViewState را با یک `GET` تازه بازیابی کنید.

### اصول ایمنی و هم‌زمانی (الزامی برای عملیات مالی)
- اجرا پشت همان **`Mutex` اشتراکی** درخواست‌های شبکه؛ عملیات خروج هنگام در جریان بودن درخواست روزفروش صف یا اجرا نشود.
- **ممنوعیت کامل خرید خودکار و تکرار خودکار (No Auto-Buy / No Auto-Retry):** خرید روزفروش دارای اثر مالی مستقیم و غیرقابل لغو در این صفحه است؛ تنها با لمس و تأیید صریح کاربر ارسال شود و لمس مکرر دکمه‌ی ذخیره با **Debounce** و غیرفعال‌سازی دکمه تا پایان پاسخ مهار گردد.
- **بازیابی خطای شبکه در حین خرید:** اگر حین `btnSave` خطای شبکه یا Timeout رخ دهد، وضعیت در سرور نامعلوم است؛ **پیش از هر تلاش مجدد، ابتدا `imgbtnGoToDate` ارسال شود** تا در صورت تغییر وضعیت ردیف به `PURCHASED` از خرید تکراری یا خطای کاذب جلوگیری شود.

---

## ۸. خطاها و پیام‌های سرور

| نوع (`type`) | عنوان | متن پیام | وضعیت |
|---|---|---|---|
| `success` | `عملیات موفق!` | `خرید روزفروش با موفقیت انجام شد` | `[اندازه‌گیری]` |
| `error` / `warning` | — | پیام‌های خطا برای خرید خارج از بازه، تمام‌شدن غذا، عبور از سقف بدهی، خرید تکراری، یا تاریخ نامعتبر | `[تأییدنشده]` |

الگوی استخراج پیام از `scriptStartupBlock`:
```kotlin
Regex("""toastify\('(\w+)',\s*'(.*?)',\s*'(.*?)'""", RegexOption.DOT_MATCHES_ALL)
```
هم‌زمان متن `#cphMain_alertBoxValue` نیز پس از هر پاسخ Delta بررسی شود.

---

## ۹. خروج از صفحه‌ی روزفروش (`ctl00$logout`) `[اندازه‌گیری]`

خروج از `DailyReservation.aspx` در ساعت `۱۳:۰۰:۴۳` به‌صورت یک **`POST` کامل و عادی (غیر AJAX)** انجام شد (`Content-Length: 9514` بایت ← `302 Found` به `/Login.aspx` و خالی کردن `ASP.NET_SessionId`) با ۷ فیلد زیر:

```text
ctl00$cphMain$txtDate=1405/09/15
__EVENTTARGET=ctl00$logout
__EVENTARGUMENT=
__VIEWSTATE=<۸۸۳۲ کاراکتر؛ آخرین پاسخ Delta>
__VIEWSTATEGENERATOR=75B13D2C
__LASTFOCUS=
__VIEWSTATEENCRYPTED=
```
همه‌ی کنترل‌های `disabled`، چک‌باکس‌های جدول و دکمه‌های `btnSave` / `imgbtnGoToDate` توسط مرورگر حذف شده بودند. این رفتار دقیقاً منطبق بر الگوریتم عمومی خروج در [سند خروج سرور و الگوی پویا](./server-logout-flow.md) است (جزئیات جدولی در [`Logout_pages_comparison.json`](../05-samples-and-fixtures/Logout_pages_comparison.json)). `[اندازه‌گیری]`

---

## ۱۰. حریم خصوصی و امنیت (`LogSanitizer` و حافظه)

1. **پالایش در `AppLogger` و `LogSanitizer`:**
   - مقادیر `#cphMain_titleBoxValue` (نام و شماره‌ی شناسایی)، `#cphMain_lblCreditValue` (اعتبار)، شناسه‌ی غذا و سلف انتخاب‌شده، `__VIEWSTATE` و کوکی‌ها نباید هرگز در لاگ‌ها ثبت شوند.
   - الگوهای `chkReserve`، `drpFood=`، `ctl00$cphMain$grdDailyReservation` و `lblCreditValue` باید در `LogSanitizer` به‌صراحت ماسک شوند.
   - تنها ثبت متادیتای غیرحساس (نوع عملیات: `goto_date`/`save`، وعده: `breakfast`/`lunch`/`dinner`، نوع toast و کد HTTP) مجاز است.
2. **حذف از اسنپ‌شات دیسکی:** مشابه `MyProfile.aspx` و `FoodBasketSale.aspx`، ذخیره‌ی HTML یا Delta این صفحه روی دیسک (`pageSnapshots`) به‌دلیل وجود نام دانشجو، شماره شناسایی و اعتبار نباید انجام شود.
3. **فقط از سرور همان نشست و بدون کش دیسکی:** شناسه‌ی غذا و سلف تنها از پاسخ سرور همان کاربر خوانده شود؛ وضعیت روزفروش فقط در حافظه‌ی رم نشست بماند و با خروج پاک شود.

---

## ۱۱. برنامه‌ی آزمون پیشنهادی

1. **تست‌های واحد پارسر (روی ۳ فیکسچر Delta و HTML اولیه):**
   - پارس `DailyReservation_page_sanitized.html` و `DailyReservation_goto_locked_delta_sanitized.txt`: همه‌ی ۳ ردیف `LOCKED`، آیکن `lock24.png`، `lblBuyAmount=0`.
   - پارس `DailyReservation_goto_unlocked_delta_sanitized.txt`: ردیف ناهار (`ctl03`) بدون کلاس `aspNetDisabled`، چک‌باکس فعال، ستون وضعیت خالی، `VS=8620` و حضور `__LASTFOCUS`.
   - پارس `DailyReservation_save_success_delta_sanitized.txt`: چک‌باکس `checked`+`disabled`، `lblBuyAmount_1=360000`، `lockAcceptGreen24.png`، کاهش اعتبار به `860,000- ریال` و استخراج `toastify('success', ...)`.
   - پارس بازه‌های زمانی سه وعده (`HH:mm:ss`) از `#cphMain_messageBoxValue`، پارس قیمت بدون ویرگول و تشخیص نیم‌پرس (`style="color:#ff0000"`).
   - پارس اعتبار منفی (`-860000L`) و اطمینان از نمایش «بدهکار» با `formatCredit`.
2. **تست‌های ساخت بدنه:**
   - بدنه‌ی ۱۹ فیلدی `imgbtnGoToDate` (ارسال منوهای `disabled`، نبود چک‌باکس بدون تیک، `.x`/`.y`).
   - بدنه‌ی ۲۰ فیلدی `btnSave` (فقط یک `chkReserve=on`، حضور `__LASTFOCUS=`، نبود `.x`/`.y`، تطابق با الگوی `10076` بایتی با ViewState هم‌طول).
3. **تست‌های یکپارچه با `MockWebServer`:**
   - جریان کامل: `GET` ← انتخاب تاریخ (قفل) ← انتخاب تاریخ (باز) ← ذخیره ← خروج ۷ فیلدی (`302 /Login.aspx`).
   - Timeout وسط `btnSave`: اطمینان از ارسال `imgbtnGoToDate` پیش از هر تلاش مجدد.
   - پاسخ خطای `toastify('error', ...)` و پیام `#cphMain_alertBoxValue`.
4. **تست‌های UI / Compose:**
   - اطمینان از ارسال نشدن خرید بدون تأیید صریح کاربر، نمایش هشدار غیرمسدودکننده هنگام منفی بودن مانده و عملکرد debounce در برابر لمس دوگانه.
5. **تست روی دستگاه واقعی (حساب کاربری واقعی):**
   - خرید در ابتدا و انتهای بازه، خارج از بازه، نیم‌پرس، چند وعده، تاریخ دیگر و بررسی فروش به سبد غذایی.

---

## ۱۲. فهرست یکجا از موارد تأییدنشده (`[تأییدنشده]`)

1. **پیام و رفتار خطاها:** متن دقیق `toastify` یا `#cphMain_alertBoxValue` در حالت‌های خرید خارج از بازه (ارسال دستی `btnSave`)، عبور از سقف بدهی، تمام شدن ظرفیت غذا، خرید تکراری و تاریخ نامعتبر.
2. **تغییر منوها با autopostback (`drpFood`/`drpSelf`/`drpFoodCount`):** ساختار درخواست/پاسخ و نحوه‌ی به‌روزرسانی قیمت یا سلف‌ها پس از تغییر انتخاب کاربر.
3. **خرید نیم‌پرس و تعدادهای بیش از ۱:** کسر دقیق مبلغ نیم‌پرس از اعتبار و ساختار `drpFoodCount` وقتی تعداد > `1` مجاز باشد.
4. **خرید هم‌زمان چند وعده‌ی باز:** ارسال هم‌زمان بیش از یک `chkReserve=on` در یک درخواست `btnSave`.
5. **تاریخ‌های غیر از امروز:** رفتار صفحه برای تاریخ فردا یا روزهای گذشته در `#cphMain_txtDate`.
6. **پایان بازه و لحظه‌ی دقیق باز شدن:** رفتار دقیق سرور در مرز `13:00:03` تا `13:00:23` و پس از `14:20:00`.
7. **ضرورت فیلدها و هدرهای خاص:** حساسیت سرور به وجود `.x`/`.y` در `imgbtnGoToDate`، ارسال `__LASTFOCUS=` در `btnSave` و هدرهای `Origin`/`Referer`.
8. **دروازه‌های پیشین سامانه:** رفتار ریدایرکت `302` صفحه‌ی پیام‌های خوانده‌نشده و نظرسنجی اجباری روی `GET /Reservation/DailyReservation.aspx`.
9. **ارتباط با سبد غذایی:** آیا غذای خریداری‌شده در روزفروش از طریق `FoodBasketSale.aspx` با `drpReserveType=1` («روزفروش») قابل فروش به سبد است؟
10. **محدودیت نرخ (Rate Limit):** در ضبط، ۲۳ درخواست «انتخاب تاریخ» طی حدود ۸۰ ثانیه بدون محدودیت پذیرفته شد؛ آستانه‌ی محدودیت احتمالی سرور ناشناخته است.
