# Project-specific R8 rules. Add keep rules here when a library or reflection needs them.
# Libraries bring their own rules; SQLCipher's instructions ask the app for these.

# Only unused code goes. Names stay, so an error report can be read, and nothing here needs hiding:
# the source is public.
-dontobfuscate

# SQLCipher's native code finds these classes and their members by name.
-keep,includedescriptorclasses class net.zetetic.database.** { *; }
-keep,includedescriptorclasses interface net.zetetic.database.** { *; }

# ML Kit finds its parts by the names in the manifest and makes them with their empty constructors. Its
# own rules keep the classes but not those constructors, so reading a screenshot crashed (phone check,
# 2026-12-28). Its native code looks up more of them by name.
-keep class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_** { *; }

# CameraX makes its camera part the same way.
-keep class androidx.camera.camera2.Camera2Config$DefaultProvider { <init>(); }
