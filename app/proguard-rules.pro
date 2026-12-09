# Only used if you turn on isMinifyEnabled for release builds.
# These libraries call into native code by name, so their classes must not be renamed.
-keep class org.vosk.** { *; }
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-keep class ai.onnxruntime.** { *; }
-dontwarn java.awt.**
