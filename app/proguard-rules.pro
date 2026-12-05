# Bob Power runs outside the app: `app_process` starts this class by name.
-keep class com.bobos.shell.power.BobPowerServer { public static void main(java.lang.String[]); }

# Privileged.kt calls Shizuku.newProcess by reflection.
-keep class rikka.shizuku.Shizuku { *; }
-keep class rikka.shizuku.ShizukuRemoteProcess { *; }

# Readable crash logs from the tablet.
-keepattributes SourceFile,LineNumberTable
-dontobfuscate

# Optional pieces of libraries that are not on Android.
-dontwarn java.beans.**
-dontwarn javax.naming.**
-dontwarn org.slf4j.**
-dontwarn org.w3c.dom.bootstrap.**
-dontwarn java.lang.management.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn com.google.auto.value.AutoValue
