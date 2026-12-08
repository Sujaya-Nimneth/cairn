# SQLCipher native bindings
-keep class net.zetetic.database.** { *; }
-dontwarn net.zetetic.database.**

# Room generated implementations are referenced reflectively in a few places.
-keep class * extends androidx.room.RoomDatabase { *; }
-keep @androidx.room.Entity class * { *; }

# Kotlin serialization for backup schema
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class com.cairn.notes.data.backup.** {
    *** Companion;
}
-keepclasseswithmembers class com.cairn.notes.data.backup.** {
    kotlinx.serialization.KSerializer serializer(...);
}
