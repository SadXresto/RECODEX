# RECODEX keeps release builds unminified for predictable JADX and protobuf behavior.
# The rules below are kept so the file is ready if shrinking is enabled later.
-keep class com.google.protobuf.** { *; }
-keep class jadx.** { *; }
-keep class kotlinx.serialization.** { *; }
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-dontwarn org.slf4j.**
-dontwarn javax.annotation.**
-dontwarn java.awt.**
-dontwarn javax.swing.**
