package com.defha.montaji;

/**
 * Required third-party credits, kept on this one discreet page
 * (and in notices.txt in the source package), off normal screens.
 */
public final class LegalNotices {
    private LegalNotices() {}

    public static final String TEXT =
            "مونتاجي — تطبيق مونتاج خاص، بهوية وتصميم وكود خاصين.\n\n"
            + "يستخدم التطبيق مكتبات مفتوحة المصدر:\n\n"
            + "• AndroidX Media3 1.11.1 (محرك المعاينة والتصدير)\n"
            + "  Copyright The Android Open Source Project\n"
            + "  Apache License 2.0\n\n"
            + "• ONNX Runtime 1.20.0 (تشغيل نموذج الكابشن)\n"
            + "  Copyright Microsoft Corporation\n"
            + "  MIT License\n\n"
            + "• نموذج التعرف على الكلام Whisper (OpenAI) بصيغة ONNX\n"
            + "  من onnx-community على Hugging Face، يُنزَّل بطلبك\n"
            + "  الصريح فقط ويعمل على جهازك دون إرسال صوتك لأي خادم.\n"
            + "  MIT License\n\n"
            + "• Guava (Apache License 2.0)، Kotlin stdlib\n"
            + "  وKotlinx Coroutines (Apache License 2.0)\n\n"
            + "• أيقونات التواصل: Simple Icons (CC0-1.0)؛\n"
            + "  العلامات لأصحابها.\n\n"
            + "لا علاقة لهذا التطبيق بـ CapCut أو VivaCut أو أي\n"
            + "علامة أخرى، ولا يستخدم أصولها أو شعاراتها.";

    /** Notices file written beside an exported model zip. */
    public static String lyricsNoticesFileText() {
        return TEXT;
    }
}
