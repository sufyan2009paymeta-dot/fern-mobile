# Fern Mobile (Android)

تطبيق أندرويد بسيط كيلف موقع Fern (https://fern.atabits.com) باستعمال Capacitor.
ماشي Fern كامل مكتوب بجديد: هو غير غلاف (wrapper) كيحل النسخة ديال الويب.

## الخطوات (بلا ما تحتاج Android Studio)

1. **Fork**: سير ل https://github.com/atabits/fern وكليكي على زر **Fork** (فوق على اليمين). هادي غير باش تكون عندك نسخة ديالك للمستقبل.
2. **ريبو جديد**: فGitHub كليكي على **New repository**، سميه `fern-mobile`، وخليه Public.
3. **رفع الملفات**: فالريبو الجديد كليكي على **Add file > Upload files**، جر ليه كلشي اللي كاين فهاد الملفات (`package.json`, `capacitor.config.json`, `.gitignore`, `README.md`, ودوسي `www`). وكليكي **Commit changes**.
4. **ملف الـ workflow**: ملي كيكون الملف `.github/workflows/build-apk.yml` ما تبانش ليك فالرفع، دير هكا: **Add file > Create new file**، فخانة الاسم كتب بالضبط `.github/workflows/build-apk.yml` (الـ `/` كيدير ليك المجلدات بوحدو)، لصق فيه المحتوى ديال الملف، وCommit.
5. **بناء APK**: سير للتبويب **Actions**، كليكي على **Build Android debug APK**، ثم **Run workflow**. تسنى 5 حتى 10 دقايق.
6. **التحميل**: ملي يوصل ✅ كليكي على الـ run، ونزل لتحت لـ **Artifacts** وحمل `fern-debug-apk`. فكو الضغط (zip) وركب `app-debug.apk` فتيليفونك (خاصك تسمح بالتثبيت من مصدر خارجي).

## إلا بغيتي تبني فجهازك

```
npm install
npx cap add android
npx cap sync android
npx cap open android
```
ومن بعد Build > Build APK فAndroid Studio.

## مشاكل محتملة
- Fern مرسوم كامل فـ canvas (ماشي HTML عادي)، يعني اللمس، الكيبورد، والكتابة بالعربية ممكن يكونو ما مثاليينش. جرب الموقع فChrome قبل.
- البيانات كتبقى فالمتصفح (IndexedDB) ديال التطبيق، ما كاينش SQLite نيتيف.
- التطبيق كيحتاج أنترنت باش يحل الموقع من fern.atabits.com.

## الرخصة (AGPL-3.0)
Fern رخصتو AGPL-3.0. هاد الغلاف كيحل الموقع المستضاف بلا تعديل، وهادشي أخف. ولكن إلا ضمنتي كود Fern (مثلا wasm ديال fork ديالك) فالـ APK ووزعتيه للناس، خاصك تنشر السورس كامل ديال النسخة المعدلة تحت AGPL.
