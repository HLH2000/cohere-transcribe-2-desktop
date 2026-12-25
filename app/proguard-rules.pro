# ONNX Runtime JNI bindings and reflective classes
-keep class ai.onnxruntime.** { *; }
-keep interface ai.onnxruntime.** { *; }
-keepclassmembers class ai.onnxruntime.** { *; }

# Cohere core inference library
-keep class com.cohere.transcribe.core.** { *; }

# Google ML Kit Translate & Language ID
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.** { *; }
-keep class com.google.android.odml.** { *; }
-dontwarn com.google.mlkit.**
-dontwarn com.google.android.gms.**
-dontwarn org.checkerframework.**
-dontwarn javax.annotation.**

# OkHttp
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Kotlin coroutines
-keepclassmembers class kotlinx.coroutines.** { *; }
-keepattributes Signature, InnerClasses, EnclosingMethod, SourceFile, LineNumberTable

# llama.cpp JNI bindings (also shipped in llama-android AAR consumer rules)
-keep class net.ladenthin.llama.** { *; }

# Foxlet Bergamot / MarianMT JNI bindings
-keep class io.github.yinvoker.foxlet.** { *; }
-keep class kotlin.coroutines.jvm.internal.SpillingKt { *; }
