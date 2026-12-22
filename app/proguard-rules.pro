# libbox (gomobile) is called through JNI/reflection: keep everything it touches.
-keep class io.nekohasekai.** { *; }
-keep class go.** { *; }
-keep class * implements io.nekohasekai.libbox.PlatformInterface { *; }
-keep class * implements io.nekohasekai.libbox.StringIterator { *; }
-keep class * implements io.nekohasekai.libbox.NetworkInterfaceIterator { *; }
-dontwarn io.nekohasekai.**
-dontwarn go.**
# security-crypto / Tink
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
-dontwarn com.google.crypto.tink.**
