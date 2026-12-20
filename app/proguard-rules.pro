# Keep JNA and UniFFI callback classes used from native code.
-dontwarn java.awt.**
-keep class com.sun.jna.** { *; }
-keep class com.ytmrs.core.** { *; }
