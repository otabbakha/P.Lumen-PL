# Paho MQTT uses reflection for its logger.
-keep class org.eclipse.paho.client.mqttv3.** { *; }
-dontwarn org.eclipse.paho.client.mqttv3.**
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**

# kotlinx.serialization: keep generated serializers of our @Serializable classes.
-keepclassmembers @kotlinx.serialization.Serializable class app.plumen.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclasseswithmembers class app.plumen.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-if @kotlinx.serialization.Serializable class app.plumen.**
-keepclassmembers class <1>$Companion { kotlinx.serialization.KSerializer serializer(...); }

# Room entities and WorkManager workers are created by reflection.
-keep class * extends androidx.work.ListenableWorker { <init>(...); }

# Optional annotations referenced by Tink (security-crypto) and OkHttp.
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Obfuscate everything else; rename packages into one flat namespace.
-repackageclasses ''
-allowaccessmodification
