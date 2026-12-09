# Keep JNI / native bridge classes for sherpa-onnx
-keep class com.k2fsa.sherpa.onnx.** { *; }
-keepclassmembers class com.k2fsa.sherpa.onnx.** { *; }

# Keep MediaSessionCompat & MediaStyle Binder/Parcelable classes for background notification
-keep class android.support.v4.media.** { *; }
-keep class androidx.media.** { *; }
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
