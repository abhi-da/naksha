# The native map library finds these classes, methods and fields by name.
-keep class org.maplibre.android.** { *; }
-keep interface org.maplibre.android.** { *; }
-keep class org.maplibre.geojson.** { *; }
# Gson is read by the native library too. Leaving this out crashed version 1.0.
-keep class com.google.gson.** { *; }
# BRouter finds the class of its road model by the name written in a profile.
-keep class btools.router.** { *; }
-keepattributes Signature, *Annotation*, InnerClasses, EnclosingMethod, SourceFile, LineNumberTable
-keep class app.naksha.** { *; }
-dontobfuscate
-dontwarn **
