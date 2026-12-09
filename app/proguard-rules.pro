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
# ---------------------------------------------------------------------------
# VipDesk: o app conversa com a API via Gson/Retrofit por reflexão. Sem estas
# regras o R8 renomeia os campos dos modelos e o JSON chega vazio no release.
# ---------------------------------------------------------------------------

# Modelos de API e estruturas serializadas pelo app (fila offline, payloads)
-keep class br.com.vipdesk.mobile.data.model.** { *; }
-keep class br.com.vipdesk.mobile.data.outbox.PendingMessage { *; }
-keepclassmembers,allowobfuscation class * {
    @com.google.gson.annotations.SerializedName <fields>;
}

# Gson: TypeToken genérico e adapters
-keepattributes Signature, InnerClasses, EnclosingMethod, *Annotation*
-keep class com.google.gson.reflect.TypeToken { *; }
-keep class * extends com.google.gson.reflect.TypeToken
-keep class * implements com.google.gson.TypeAdapterFactory
-keep class * implements com.google.gson.JsonSerializer
-keep class * implements com.google.gson.JsonDeserializer

# Retrofit (interfaces com suspend + Response<T>)
-keepattributes RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations, AnnotationDefault
-keep,allowobfuscation,allowshrinking interface retrofit2.Call
-keep,allowobfuscation,allowshrinking class retrofit2.Response
-keep,allowobfuscation,allowshrinking class kotlin.coroutines.Continuation
-keep interface br.com.vipdesk.mobile.data.api.ApiService { *; }

# Pusher (socket em tempo real)
-keep class com.pusher.** { *; }
-dontwarn com.pusher.**
-dontwarn org.slf4j.**
