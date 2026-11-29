# Minified release APK, signed with the debug key so it installs without a release keystore.
-keepattributes SourceFile,LineNumberTable
-keep class com.guacrs.aihub.data.** { *; }
-keep class * extends androidx.room.RoomDatabase
-keep class androidx.security.crypto.** { *; }
-dontwarn com.google.crypto.tink.**
-dontwarn javax.annotation.**
