# kotlinx.serialization keeps generated serializers; add explicit rules for models referenced reflectively.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class ai.kestrel.desk.data.** { *; }
-keep,includedescriptorclasses class ai.kestrel.desk.data.**$$serializer { *; }
-dontwarn okhttp3.**
-dontwarn okio.**
