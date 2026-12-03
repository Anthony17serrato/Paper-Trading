# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers @kotlinx.serialization.Serializable class com.papertrading.** {
    *** Companion;
    *** INSTANCE;
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.papertrading.**$$serializer { *; }

# WorkManager 2.10 creates its Room database (WorkDatabase_Impl) reflectively through the no-arg
# constructor. Room 2.6's own rule keeps the class but not the constructor, and R8 full mode (the
# AGP 8+ default) strips it, so the release build crashed at startup in InitializationProvider.
-keep class * extends androidx.room.RoomDatabase { <init>(); }
