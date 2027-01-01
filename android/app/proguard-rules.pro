# JNA looks up native functions, structure fields and callback methods by their original names.
-keep class com.sun.jna.** { *; }
-keep interface net.akazakov.unitcast.bindings.** extends com.sun.jna.Library { *; }
-keep class net.akazakov.unitcast.bindings.** extends com.sun.jna.Structure { *; }
-keep interface net.akazakov.unitcast.bindings.** extends com.sun.jna.Callback { *; }
-keep class net.akazakov.unitcast.bindings.** implements com.sun.jna.Callback { *; }
