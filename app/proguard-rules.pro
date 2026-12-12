# Rules for R8 when it shrinks and optimizes the app (the release and optimized build types).

# JSch (SFTP) finds its ciphers, key exchanges and signatures by class name at run time, so keep all of it.
-keep class com.jcraft.jsch.** { *; }
# Optional parts JSch can use when they are present; Android has none of them.
-dontwarn com.sun.jna.**
-dontwarn org.ietf.jgss.**
-dontwarn org.apache.logging.log4j.**
-dontwarn org.slf4j.**
-dontwarn org.newsclub.net.unix.**
-dontwarn org.bouncycastle.**
-dontwarn javax.annotation.**

# Glance stores the widgets' class names and looks them up after an update, so they must stay the same in every build.
-keepnames class * extends androidx.glance.appwidget.GlanceAppWidget
