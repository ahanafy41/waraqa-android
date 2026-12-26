# Keep JNI and Chaquopy reflection contracts for future R8 opt-in.
-keep class io.github.ahanafy41.waraqa.bridge.OrtBridge {
    public *;
}

-keep class io.github.ahanafy41.waraqa.bridge.OrtOutputMeta {
    public *;
}

-keep class io.github.ahanafy41.waraqa.bridge.PdfRenderBridge {
    public *;
}

-keep class io.github.ahanafy41.waraqa.bridge.PdfPageRenderCallback {
    public *;
}

# Keep kotlinx.serialization generated serializers.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
