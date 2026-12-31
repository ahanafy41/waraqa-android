# ورقة أندرويد — Waraqa Reader (Android)

تطبيق أندرويد مفتوح المصدر (Apache-2.0) يعمل أوفلاين بالكامل، مصمّم خصيصاً للمكفوفين ومستخدمي قارئات الشاشة (**TalkBack** و **Jieshuo**) لقراءة وتحويل الكتب العربية المصوّرة (الحديثة والتراثية) باستخدام محرك [Waraqa](https://github.com/ieasybooks/waraqa) المبني على ONNX.

---

## المزايا الرئيسية

*   **قراءة تدريجية سطر بسطر وصفحة بصفحة:** افتح كتاب PDF عربي مصوّر أو مجموعة صور صفحات، وابدأ القراءة سطر بسطر فور انتهاء الصفحة الأولى مع حفظ تلقائي لموضع القراءة (الصفحة والسطر).
*   **دعم كامل لهيكل كتب التراث العربي:** التشكيل، المتن، الشرح، الهوامش السفلية، الحواشي، العناوين، أبيات الشعر، والجداول.
*   **تحويل في الخلفية إلى 7 صيغ:** `TXT`، `Markdown`، `HTML`، `DOCX` (Word)، `EPUB 3`، `JSONL`، و `Searchable PDF` (قابل للبحث والنسخ)، مع دعم إغلاق الشاشة والإيقاف والاستئناف من آخر صفحة مكتملة.
*   **قراءة سريعة للصور:** استخراج فوري للنص العربي من أي صورة أو لقطة شاشة (عبر التطبيق أو عبر زر المشاركة من أي تطبيق آخر).
*   **مدير نماذج مرن وإعدادات كاملة:** تحميل النماذج مرة واحدة أوفلاين بالتحقق الكامل بـ SHA-256، مع التحكم الكامل في جميع إعدادات محرك Waraqa والذاكرة والوصول الشامل.
*   **تحديثات آمنة داخل التطبيق:** فحص وتثبيت التحديثات الرسمية الموقّعة بمفتاح دائم من GitHub Releases (اختياري وقابل للتعطيل للعمل الأوفلاين الصارم).
*   **خصوصية كاملة:** صفر حسابات، صفر تتبّع، وصفر إرسال لنصوص الكتب أو الصور لأي خادم سحابي.

---

## الوثائق والمواصفات المعمارية

*   **دليل الاستخدام السريع للمكفوفين:** [docs/USER_GUIDE_AR.md](docs/USER_GUIDE_AR.md)
*   **وثيقة التصميم المعماري (مراجعة السمكة الذهبية EGM):** [docs/designs/waraqa-android.md](docs/designs/waraqa-android.md)
*   **مواصفة الواجهات وتجربة قارئ الشاشة (TalkBack & Jieshuo):** [docs/specs/ui-accessibility-spec.md](docs/specs/ui-accessibility-spec.md)
*   **خطة التنفيذ التفصيلية (مهام وملفات):** [docs/superpowers/plans/2026-12-26-waraqa-android-plan.md](docs/superpowers/plans/2026-12-26-waraqa-android-plan.md)
*   **فهرس وثائق التصميم:** [docs/designs/SITEMAP.md](docs/designs/SITEMAP.md)
*   **قواعد المساهمة وانضباط الكود الإنتاجي:** [CONTRIBUTING.md](CONTRIBUTING.md)

---

## البنية المختصرة للمشروع

```text
waraqa-android/
├── app/
│   └── src/main/
│       ├── java/io/github/ahanafy41/waraqa/
│       │   ├── bridge/     # جسور ONNX Runtime و PdfRenderer والصور والذاكرة
│       │   ├── domain/     # نماذج البيانات وتنقية المسارات ونطاق الصفحات
│       │   ├── models/     # فهرس النماذج (SHA-256) ومحمّل WorkManager
│       │   ├── service/    # الخدمة الخلفية OcrForegroundService والتصدير
│       │   ├── storage/    # تخزين الكتب (ملف ذري لكل صفحة) والإعدادات
│       │   ├── ui/         # 3 تبويبات Jetpack Compose RTL متوافقة مع قارئات الشاشة
│       │   └── update/     # فحص وتثبيت التحديثات الموقّعة من GitHub Releases
│       ├── python/
│       │   ├── bridge/     # جسور خفيفة (ort_shim, clipper_shim, streaming_pdf)
│       │   └── vendor/     # كود Waraqa الأصلي غير المعدّل (يُجلب عبر sync script)
│       └── assets/fonts/   # خط عربي ثابت (Noto Naskh Arabic, SIL OFL) للـ PDF
├── scripts/                # check_rules.py و sync_vendor_waraqa.sh
├── tests/python/           # اختبارات الجسور والتطابق واستخراج نص PDF
└── .github/workflows/      # بناء APK موقّع + فحص تحديثات Waraqa أسبوعياً
```

---

## الرخصة وحقوق التطوير والإسناد

*   **تطوير تطبيق أندرويد:** أحمد حنفي ([ahanafy41/waraqa-android](https://github.com/ahanafy41/waraqa-android)) — رخصة **Apache-2.0**.
*   المحرك والنماذج: مبني فوق [ieasybooks/waraqa](https://github.com/ieasybooks/waraqa) (Apache-2.0) ونماذج [ieasybooks-org/waraqa](https://huggingface.co/ieasybooks-org/waraqa).
*   الخط العربي المدمج: Noto Naskh Arabic (SIL Open Font License 1.1).
