# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Uncomment this to preserve the line number information for
# debugging stack traces.
#-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# hide the original source file name.
#-renamesourcefileattribute SourceFile

-keep class com.ai.assistance.shower.ShowerBinderContainer { *; }
-keep class com.ai.assistance.shower.IShowerService { *; }
-keep class com.ai.assistance.shower.IShowerVideoSink { *; }

-keep class com.lyneon.cytoidinfoquerier.service.FileService { *; }
-keep class com.lyneon.cytoidinfoquerier.IFileService { *; }
-keep interface com.lyneon.cytoidinfoquerier.IFileService { *; }

-keepclassmembers class * implements android.os.Parcelable {
    public static final ** CREATOR;
}

-keep class com.twent.data.auth.SupabaseAuthRepository$SessionResponse { *; }
-keep class com.twent.data.auth.SupabaseAuthRepository$UserResponse { *; }
-keep class com.twent.data.auth.SupabaseAuthRepository$ErrorResponse { *; }
-keep class com.twent.data.auth.SupabaseAuthRepository$SubscriptionStatus { *; }
-keep class com.twent.data.auth.AuthResult { *; }
-keep class com.twent.data.auth.AuthResult$Success { *; }
-keep class com.twent.data.auth.AuthResult$EmailSent { *; }
-keep class com.twent.data.auth.AuthResult$Error { *; }

# Gson general rules
-keepattributes Signature
-keepattributes *Annotation*
-keep class com.google.gson.** { *; }
-keep class * implements com.google.gson.TypeAdapterFactory
-keep class * implements com.google.gson.JsonSerializer
-keep class * implements com.google.gson.JsonDeserializer
-keepclassmembers,allowobfuscation class * {
  @com.google.gson.annotations.SerializedName <fields>;
}

# Preserve Gson generic signatures
-keepclassmembers,allowobfuscation,allowshrinking class com.google.gson.reflect.TypeToken
-keep,allowobfuscation,allowshrinking class * extends com.google.gson.reflect.TypeToken

# Chrome Custom Tabs
-keep class androidx.browser.** { *; }

# Rules to suppress R8 warnings about missing classes
# SVG Support
-dontwarn com.caverock.androidsvg.SVG
-dontwarn com.caverock.androidsvg.SVGParseException

# Java AWT classes (not available on Android)
-dontwarn java.awt.**
-dontwarn java.awt.color.**
-dontwarn java.awt.geom.**
-dontwarn java.awt.image.**

# Image processing libraries
-dontwarn javax.imageio.**
-dontwarn javax.xml.stream.**

# Saxon XML
-dontwarn net.sf.saxon.**

# Apache Batik
-dontwarn org.apache.batik.**

# OSGi Framework
-dontwarn org.osgi.framework.**

# XZ compression
-dontwarn org.tukaani.xz.**

# POI dependencies
-dontwarn org.apache.poi.xslf.draw.**
-dontwarn org.apache.poi.xslf.usermodel.**
-dontwarn org.apache.poi.util.**

# PDF Box dependencies
-dontwarn org.apache.pdfbox.**
-dontwarn org.apache.fontbox.**

# Apache commons compress
-dontwarn org.apache.commons.compress.archivers.sevenz.**

# xmlbeans
-dontwarn org.apache.xmlbeans.**

# GIF handling
-dontwarn pl.droidsonroids.gif.**

# Reactor BlockHound integration with Netty
-dontwarn reactor.blockhound.integration.BlockHoundIntegration
-dontwarn io.netty.util.internal.Hidden$NettyBlockHoundIntegration

# R8: Missing/desktop-only classes referenced transitively
-dontwarn com.gemalto.jp2.JP2Decoder
-dontwarn io.micrometer.context.ContextAccessor
-dontwarn javax.lang.model.SourceVersion
-dontwarn javax.lang.model.element.**
-dontwarn javax.lang.model.type.**
-dontwarn javax.lang.model.util.**
-dontwarn javax.management.MBeanException
-dontwarn javax.management.ReflectionException
-dontwarn net.i2p.crypto.eddsa.**
-dontwarn autovalue.shaded.com.squareup.javapoet.$
-dontwarn org.apache.sshd.common.util.security.eddsa.**

# ToolNeuron AARs are built with Kotlin 2.2 (metadata 2.2.0) while app is on 1.9;
# keep their code and suppress the coroutine-internal mismatch until Kotlin upgrade.
-keep class com.dark.gguf_lib.** { *; }
-keep class com.dark.sherpa.** { *; }
-keep class com.dark.sd.** { *; }
-keep class com.dark.tn_security.** { *; }
-keep class kotlin.coroutines.** { *; }
-keep class kotlinx.coroutines.** { *; }
-dontwarn kotlin.coroutines.jvm.internal.SpillingKt
-dontwarn kotlin.coroutines.**
-dontwarn kotlinx.coroutines.**

# Llama JNI — nativeGetMethodID("onToken","(Ljava/lang/String;)Z") is literal.
# R8 renames the interface/anon impl to ae.a and strips the method → NoSuchMethodError.
# Broadened: anon is synth in both llama module and provider dispatch (R8 fullMode
# renames even -keep members if signature misses final).
-keep class com.ai.assistance.llama.** { *; }
-keep class com.twent.api.chat.llmprovider.** { *; }
-keep interface com.ai.assistance.llama.LlamaNative$GenerationCallback { *; }
-keepclassmembers class * implements com.ai.assistance.llama.LlamaNative$GenerationCallback {
    boolean onToken(java.lang.String);
    <methods>;
}
-keepclassmembers class com.ai.assistance.llama.LlamaSession$* { *; }
-keepclasseswithmembers class * {
    native <methods>;
}
# Keep Llama provider stack so R8 does not inline/obfuscate the dispatcher that calls withContext
-keep class com.twent.api.chat.llmprovider.LlamaProvider { *; }
-keep class com.twent.api.chat.llmprovider.LlamaProvider$* { *; }
-keepattributes InnerClasses,EnclosingMethod