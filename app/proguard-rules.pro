-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod,JavascriptInterface
-renamesourcefileattribute SourceFile

# Room entities, converters, database & Kotlinx Serialization models
-keep class com.zeder11.kejian.data.** { *; }
-keep class * extends androidx.room.RoomDatabase { *; }

-keepclassmembers class * {
    @kotlinx.serialization.Serializable <fields>;
}
-keep,includedescriptorclasses class com.zeder11.kejian.**$$serializer { *; }
-keepclassmembers class com.zeder11.kejian.** {
    *** Companion;
}
-keepclasseswithmembers class com.zeder11.kejian.** {
    kotlinx.serialization.KSerializer serializer(...);
}

-keep enum com.zeder11.kejian.logic.ExamReminderStage { *; }

-dontwarn org.slf4j.**
