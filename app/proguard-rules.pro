# Keep ATrans service, manifest components, and OkHttp/DataStore intact under R8
-keep class com.watranslate.app.accessibility.WhatsAppAccessibilityService { *; }
-keep class com.watranslate.app.WaTranslateApp { *; }
-keep class com.watranslate.app.MainActivity { *; }
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
