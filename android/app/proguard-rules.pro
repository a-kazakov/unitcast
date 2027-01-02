# JNA looks up native functions, structure fields and callback methods by their original names.
-keep class com.sun.jna.** { *; }
-keep interface net.akazakov.unitcast.bindings.** extends com.sun.jna.Library { *; }
-keep class net.akazakov.unitcast.bindings.** extends com.sun.jna.Structure { *; }
-keep interface net.akazakov.unitcast.bindings.** extends com.sun.jna.Callback { *; }
-keep class net.akazakov.unitcast.bindings.** implements com.sun.jna.Callback { *; }

# The library for the model of the phone finds its own classes by their names.
-keep class com.google.mlkit.genai.** { *; }
-keep class com.google.android.gms.internal.mlkit_genai_common.** { *; }
-keep class com.google.android.gms.internal.mlkit_genai_prompt.** { *; }

# ML Kit makes the objects that register its parts from the names in the manifest. The rule of the library keeps only the
# classes, and R8 removes a constructor that no rule names.
-keep class * implements com.google.firebase.components.ComponentRegistrar { public <init>(); }

# Desktop JNA window helpers are unreachable on Android.
-dontwarn java.awt.Component
-dontwarn java.awt.GraphicsEnvironment
-dontwarn java.awt.HeadlessException
-dontwarn java.awt.Window
