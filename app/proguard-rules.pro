# R8 rules for release builds (minifyEnabled + shrinkResources).
# Hilt, Compose, Firebase, AndroidX and kotlin-parcelize ship their own consumer rules.

# Keep file/line info so Crashlytics and Play Console can show readable stack traces
# (the mapping file is uploaded by the Crashlytics plugin and bundled into the AAB for Play).
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Crashlytics: keep custom exception names readable.
-keep public class * extends java.lang.Exception

# Enums looked up by name: NeuTheme is persisted in SharedPreferences ("selected_theme")
# and ConversionOrigin is passed to ConversionService as a string extra.
-keepclassmembers enum com.rajatnagpure.pcmplayerconverter.ui.theme.NeuTheme { <fields>; }
-keepclassmembers enum com.rajatnagpure.pcmplayerconverter.service.ConversionOrigin { <fields>; }
