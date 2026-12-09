# Debug logging is a user-facing setting, so Log calls must survive R8.
# Never add -assumenosideeffects for android.util.Log here.
-keep class com.drdisagree.teledrive.core.common.SafeLog { *; }
-keep class android.util.Log { *; }

# TDLib is reached through JNI, so its classes and native callbacks must stay.
-keep class org.drinkless.tdlib.** { *; }
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}

# Room entities are constructed reflectively by generated code.
-keep class com.drdisagree.teledrive.data.local.entity.** { *; }
-keep class com.drdisagree.teledrive.data.local.dao.** { *; }

# kotlinx.serialization keeps generated serializers on the classes themselves.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class com.drdisagree.teledrive.data.remote.telegram.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclasseswithmembers class com.drdisagree.teledrive.data.remote.telegram.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# JSch's core uses package-private reflective constructors. Keeping only algorithm
# names is insufficient: the caller must remain in the same runtime package.
# Exclude optional desktop agents, logging adapters and unused Kerberos auth.
-keeppackagenames com.jcraft.jsch.**
-keep class !com.jcraft.jsch.JUnixSocketFactory,!com.jcraft.jsch.PageantConnector,!com.jcraft.jsch.Log4j2Logger,!com.jcraft.jsch.Slf4jLogger,!com.jcraft.jsch.UserAuthGSSAPIWithMIC,com.jcraft.jsch.* { *; }
-keep class com.jcraft.jsch.jce.** { *; }
-keep class com.jcraft.jsch.bc.** { *; }
-keep class com.jcraft.jsch.jbcrypt.** { *; }
-keep class com.jcraft.jsch.jzlib.** { *; }

# The release DEX smoke test calls these actual application entry points.
-keep class com.drdisagree.teledrive.core.remote.WorkspaceProfile { *; }
-keep class com.drdisagree.teledrive.core.remote.SftpWorkspace { *; }

# JSch includes an optional desktop Unix-domain socket adapter. Android Remote
# Workspace uses TCP SFTP, never that adapter or SSH agent forwarding. These
# exact optional dependency warnings do not apply to the Android connection.
-dontwarn org.newsclub.net.unix.AFUNIXServerSocketChannel
-dontwarn org.newsclub.net.unix.AFUNIXSocketAddress
-dontwarn org.newsclub.net.unix.AFUNIXSocketChannel
