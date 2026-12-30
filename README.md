# مونتاجي — Montaji

**محرر فيديو كامل على هاتفك: قص، نصوص، فلاتر، كابشن تلقائي، تصدير بلا علامة مائية**
**A full video editor on your phone: trim, text, filters, auto-captions, export with no watermark**


تطبيق مونتاج أندرويد عربي (RTL) بهوية وكود خاصين، ونسخة كمبيوتر
(`desktop/Montaji-Desktop.html`) ملف واحد يعمل دون إنترنت في
Chrome/Edge. لا علاقة له بـ CapCut أو VivaCut أو أي علامة أخرى ولا
يستخدم أصولها.

An Arabic (RTL) Android video editor with its own identity and code,
plus a desktop version (`desktop/Montaji-Desktop.html`), a single
file that runs offline in Chrome/Edge. It is not affiliated with
CapCut, VivaCut or any other brand and uses none of their assets.

## المزايا / Features

- **تحرير كامل**: قص ودمج وتقسيم وترتيب ونسخ المقاطع، صور
  كملصقات/مقاطع، سرعة 0.25x–3x مع الحفاظ على النبرة، تدوير وعكس،
  خط زمني متعدد الطبقات بمقابض قص ومغناطيسية وتكبير.
- **Full editing**: trim, merge, split, reorder and duplicate clips;
  images as stickers/clips; 0.25x–3x speed with pitch kept; rotate
  and flip; multi-layer timeline with trim handles, snapping, zoom.
- **نصوص متحركة وملصقات**، 11 فلترًا مع سطوع/تباين/تشبع، 6
  انتقالات بمدة قابلة للضبط، مؤثرات وحركة نص بإطارات مفتاحية،
  قوالب جاهزة، تراجع وإعادة.
- **Animated text and stickers**, 11 filters with
  brightness/contrast/saturation, 6 transitions with adjustable
  duration, effects and keyframed text motion, ready templates,
  undo/redo.
- **صوت**: موسيقى بمستوى ودخول/خروج تدريجي وتكرار، تعليق صوتي
  مسجل داخل التطبيق، تحكم بصوت المقاطع، حذف لحظات الصمت والكلمات
  الزائدة على الجهاز.
- **Audio**: music with level, fades and loop; in-app voice-over;
  per-clip volume; on-device silence and filler-word removal.
- **كابشن عربي/إنجليزي تلقائي** بنموذج Whisper يعمل على الجهاز
  دون إنترنت بعد تنزيله مرة واحدة بضغطتك الصريحة (النموذج غير
  مضمّن في التطبيق ولا في هذا المستودع)، مع استيراد/تصدير SRT.
- **Automatic Arabic/English captions** with an on-device Whisper
  model that runs offline after a one-time download on your explicit
  tap (the model is bundled neither in the app nor in this
  repository), plus SRT import/export.
- **تصدير MP4** (H.264+AAC) بجودة 720p–4K و24/30/60 إطارًا، أبعاد
  9:16 و16:9 و1:1 و4:5 و3:4 والأصلية، **بدون علامة مائية**.
- **MP4 export** (H.264+AAC) at 720p–4K, 24/30/60 fps, 9:16, 16:9,
  1:1, 4:5, 3:4 and original aspect ratios, **no watermark**.

## المطوّر / Developer

**Dev Mishari** — داخل التطبيق قسم «معلوماتي» فيه روابط التواصل:
واتساب، تيليغرام [@TheLoneSpider](https://t.me/TheLoneSpider)،
القناة [TheLoneSpiderDev](https://t.me/TheLoneSpiderDev)، إنستغرام
[@dev_mishari](https://instagram.com/dev_mishari)، يوتيوب
[@thelonespiderdev](https://youtube.com/@thelonespiderdev)، وزر
GitHub يربط هذا المستودع.

Inside the app, the «معلوماتي» (My info) section links the developer's
public contact channels and this GitHub repository.

## البناء / Build

المتطلبات: JDK 17، Android SDK ‏(`platforms;android-36` +
`build-tools;36.0.0`)، و`curl` و`python3` لأول بناء فقط.

```bash
./build.sh            # ينتج Montaji.apk
./tests/run.sh        # اختبارات المنطق على JVM
```

لا Gradle: البناء بأدوات أندرويد مباشرة (aapt2 + javac + d8 +
zipalign + apksigner). المكتبات الثنائية وبيانات اللغة والخطوط **ليست
في هذا المستودع** (لقطة نصية فقط)؛ `fetch-deps.sh` يجلبها أول مرة من
مصادرها الرسمية (Maven Central / Google Maven / JitPack / GitHub)
ويتحقق من بصمة SHA-256 لكل ملف قبل استخدامه، ثم تُحفظ محليًا
ويُتخطى جلبها بعد ذلك.

أول بناء يولّد مفتاح توقيع خاصًا بالباني
(`*-release.p12` + `signing.properties`) — احتفظ بهما سرًا وبنسخة
احتياطية، فالنسخ القادمة يجب أن تُوقَّع بالمفتاح نفسه لتثبت فوق
هذه النسخة. البناء من هذا السورس **ليس** موقّعًا بمفتاح المطوّر
الرسمي ولا يحدّث تثبيتًا رسميًا.

Requirements: JDK 17, Android SDK (`platforms;android-36` +
`build-tools;36.0.0`), plus `curl` and `python3` for the first build.
No Gradle — the build uses the Android tools directly. Binary
libraries, language data and fonts are **not stored in this
repository** (text-only snapshot); `fetch-deps.sh` downloads them once
from their official sources (Maven Central / Google Maven / JitPack /
GitHub), verifying a pinned SHA-256 for every file. The first build
generates your own builder signing key — keep it private and backed
up. Builds from this source are not signed with the developer's
official key and cannot update an official install.

ملاحظة: مونتاجي يحتاج **build-tools 36.0.0 ومنصة android-36**
للبناء (الهدف minSdk 26 وtargetSdk 34)، لأن مكتبات Media3 1.11.1
تتطلب أدوات أحدث.

Note: Montaji needs **build-tools 36.0.0 and the android-36
platform** to build (minSdk 26, targetSdk 34), because the Media3
1.11.1 libraries require newer tools.

## المكتبات والرخص / Libraries and licenses

كود التطبيق نفسه برخصة MIT (انظر [LICENSE](LICENSE)). المكتبات
الثنائية تُجلب وقت البناء ولا تُرفع هنا: AndroidX Media3 وGuava
وKotlin/Kotlinx Coroutines (Apache-2.0)، ONNX Runtime (MIT)،
أيقونات Simple Icons (CC0-1.0)، وJSON-java للاختبارات فقط
(رخصته في THIRD-PARTY-NOTICES). نموذج Whisper (MIT) يُنزَّل داخل
التطبيق بضغطتك فقط. التفاصيل والمصادر والبصمات في
[THIRD-PARTY-NOTICES.txt](THIRD-PARTY-NOTICES.txt) ومجلد
[licenses/](licenses/)، وتبقى مع أي بناء.

The app code is MIT-licensed (see [LICENSE](LICENSE)). Binary
libraries are fetched at build time, not stored here: AndroidX
Media3, Guava and Kotlin/Kotlinx Coroutines (Apache-2.0), ONNX
Runtime (MIT), Simple Icons brand marks (CC0-1.0), JSON-java for
tests only. The Whisper model (MIT) downloads in-app only on your
tap. Details, sources and hashes are in
[THIRD-PARTY-NOTICES.txt](THIRD-PARTY-NOTICES.txt) and
[licenses/](licenses/) and must stay with any build.
