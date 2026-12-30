# المساهمة / Contributing

شكرًا لاهتمامك. افتح Issue لوصف الفكرة أو الخطأ قبل إرسال تعديل كبير،
واشرح خطوات إعادة إنتاج أي خطأ ونوع الجهاز ونسخة أندرويد. شغّل
`./tests/run.sh` قبل الإرسال، ولا تضف صلاحيات جديدة دون شرح سببها،
ولا ترفع مفاتيح توقيع أو مكتبات ثنائية — المكتبات تُجلب بـ
`fetch-deps.sh` من مصادرها الرسمية ببصمات مثبّتة.

Thanks for your interest. Open an issue describing the idea or bug before
a large change, including reproduction steps, device and Android
version. Run `./tests/run.sh` before submitting, do not add new
permissions without explaining why, and never commit signing keys or
binary libraries — dependencies are fetched by `fetch-deps.sh` from
their official sources with pinned SHA-256 hashes.
