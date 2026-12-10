# SQLCipher native JNI bindings
-keep class net.zetetic.database.** { *; }

# Kotlinx Serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.autoledger.**$$serializer { *; }
-keepclassmembers class com.autoledger.** {
    *** Companion;
}

# Jakarta Mail / Angus Mail providers (desktop-only optional classes on Android)
-keep class jakarta.mail.** { *; }
-keep class org.eclipse.angus.mail.** { *; }
-dontwarn javax.activation.**
-dontwarn java.awt.**
-dontwarn javax.security.sasl.**
-dontwarn javax.security.auth.callback.**
-dontwarn org.graalvm.nativeimage.**
