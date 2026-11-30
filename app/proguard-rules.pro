# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class com.smarttranslator.pro.** {
    *** Companion;
}
-keepclasseswithmembers class com.smarttranslator.pro.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.smarttranslator.pro.**$$serializer { *; }
# Tesseract (JNI)
-keep class com.googlecode.tesseract.android.** { *; }
# OkHttp
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
