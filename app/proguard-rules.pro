# Keep JNI / native bridge classes and callbacks for sherpa-onnx
-keep class com.k2fsa.sherpa.onnx.** { *; }
-keepclassmembers class com.k2fsa.sherpa.onnx.** { *; }

# Keep Kotlin Function1 callback signatures used by OfflineTts.generateWithCallback
-keep class kotlin.jvm.functions.Function1 { *; }
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Keep Room entities & DAOs
-keep class com.example.localtts.data.** { *; }
-keepclassmembers class * {
    @androidx.room.* <methods>;
}

# Optional codecs/platform classes referenced by OkHttp & Commons Compress
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn org.apache.commons.compress.**
-dontwarn org.tukaani.xz.**
-dontwarn java.lang.management.**
