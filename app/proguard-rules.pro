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

-keep class io.github.ahanafy41.waraqa.bridge.PageRenderCallback {
    public *;
}

# Keep kotlinx.serialization generated serializers.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}

# Keep Chaquopy Python bridge and ONNX Runtime JNI classes.
-keep class com.chaquo.** { *; }
-dontwarn com.chaquo.**
-keep class ai.onnxruntime.** { *; }
-dontwarn ai.onnxruntime.**

# Keep MNN JNI bridge contracts.
-keep class io.github.ahanafy41.waraqa.bridge.MnnNativeLib {
    public *;
    native <methods>;
}
-keep class io.github.ahanafy41.waraqa.bridge.MnnBridge {
    public *;
}
-keep class io.github.ahanafy41.waraqa.bridge.InferenceEngineRouter {
    public *;
}
