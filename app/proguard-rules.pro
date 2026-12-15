# ProGuard / R8 rules for BSPlan
# Tuned for R8 optimization on Android 12+ (Onyx Boox Note Air 3 C, arm64-v8a)

#==============================================================================
# DEBUGGING - Keep line numbers for crash reports
#==============================================================================
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

#==============================================================================
# ONYX SDK - CRITICAL: Reflection-heavy, JNI callbacks
#==============================================================================
# The Onyx SDK uses reflection and native code to call these classes;
# RawInputCallback is invoked by the native stylus driver via reflection.
-keep class com.onyx.android.sdk.** { *; }
-keep interface com.onyx.android.sdk.** { *; }

-keep class * extends com.onyx.android.sdk.pen.RawInputCallback { *; }
-keep class * implements com.onyx.android.sdk.pen.RawInputCallback { *; }

-keep class com.onyx.android.sdk.pen.TouchHelper { *; }
-keep class com.onyx.android.sdk.pen.data.** { *; }
-keep class com.onyx.android.sdk.data.note.** { *; }
-keep class com.onyx.android.sdk.api.device.epd.** { *; }
-keep class com.onyx.android.sdk.device.** { *; }
-keep class com.onyx.android.sdk.rx.** { *; }

#==============================================================================
# ROOM DATABASE - Entities, DAOs, TypeConverters
#==============================================================================
-keep class * extends androidx.room.RoomDatabase { *; }
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }

-keep class com.bsplan.app.data.db.DayPage { *; }
-keep class com.bsplan.app.data.db.CalendarEvent { *; }
-keep class com.bsplan.app.data.db.BooxNote { *; }
-keep class com.bsplan.app.data.db.BooxNotePage { *; }
-keep class com.bsplan.app.data.db.Kv { *; }
-keep class com.bsplan.app.data.db.Attachment { *; }
-keep class com.bsplan.app.data.db.Image { *; }
-keep class com.bsplan.app.data.db.Folder { *; }
-keep class com.bsplan.app.data.db.Notebook { *; }
-keep class com.bsplan.app.data.db.Stroke { *; }
-keep class com.bsplan.app.data.db.Page { *; }
-keep class com.bsplan.app.data.db.TextAnnotation { *; }
-keep class com.bsplan.app.data.db.Task { *; }
-keep class com.bsplan.app.data.db.BooxNoteIndex { *; }
-keep class com.bsplan.app.data.db.BooxNoteLink { *; }
-keep class com.bsplan.app.data.db.LocalEvent { *; }
-keep class com.bsplan.app.data.db.LocalCalendar { *; }
-keep class com.bsplan.app.data.db.SummaryCache { *; }
-keep class com.bsplan.app.data.db.ConnectedAccountEntity { *; }
-keep class com.bsplan.app.data.db.CalendarSelectionEntity { *; }
-keep class com.bsplan.app.data.db.UnifiedOcrPage { *; }
-keep class com.bsplan.app.data.db.UnifiedOcrText { *; }
-keep class com.bsplan.app.data.db.EntityCooccurrence { *; }
-keep class com.bsplan.app.data.db.UserActivityPattern { *; }
-keep class com.bsplan.app.data.db.WhatsNewMessage { *; }
-keep class com.bsplan.app.data.db.*Dao { *; }
-keep class com.bsplan.app.data.db.Converters { *; }

#==============================================================================
# GSON - JSON Serialization
#==============================================================================
-keepattributes Signature
-keepattributes *Annotation*
-keepattributes RuntimeVisibleAnnotations
-keepattributes RuntimeVisibleParameterAnnotations

-keepclassmembers,allowobfuscation class * {
    @com.google.gson.annotations.SerializedName <fields>;
}

-keep class com.bsplan.app.api.** { *; }
-keep class com.bsplan.app.ai.** { *; }
-keep class com.bsplan.app.data.ai.** { *; }

# OkHttp (okhttp3 consumer rules keep PublicSuffixDatabase; no blanket keep needed)
-dontwarn okhttp3.**
-dontwarn okio.**

#==============================================================================
# KOTLINX SERIALIZATION
#==============================================================================
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt

-keep @kotlinx.serialization.Serializable class com.bsplan.app.** { *; }
-keep class com.bsplan.app.data.datastore.AppSettings { *; }
-keep class com.bsplan.app.data.datastore.EditorSettingCacheManager$* { *; }
-keep class com.bsplan.app.data.model.ParsedEventData { *; }
-keep class com.bsplan.app.data.model.RichTextSpan { *; }
-keep class com.bsplan.app.editor.utils.PenKt$* { *; }
-keep class com.bsplan.app.ocr.model.** { *; }
-keep class com.bsplan.app.ocr.semantic.classification.DictionaryLoader$* { *; }
-keep class com.bsplan.app.ocr.semantic.classification.ConceptBridgeLoader$* { *; }
-keep class com.bsplan.app.sync.BackupSchema { *; }
-keep class com.bsplan.app.sync.BackupSchema$* { *; }
-keep class com.bsplan.app.sync.FullDatabaseBackupMetadata { *; }
-keep class com.bsplan.app.update.AppUpdateChecker$* { *; }
-keep class com.bsplan.app.sleepscreen.SleepScreenContent { *; }
-keep class com.bsplan.app.io.ExportChoices { *; }

# Keep generated serializers for BSPlan classes (kotlinx-serialization consumer rules handle library types)
-keep,includedescriptorclasses class com.bsplan.app.**$$serializer { *; }
-keepclassmembers class com.bsplan.app.** {
    *** Companion;
}
-keepclasseswithmembers class com.bsplan.app.** {
    kotlinx.serialization.KSerializer serializer(...);
}

#==============================================================================
# WORKMANAGER WORKERS - Instantiated via reflection by WorkerFactory
#==============================================================================
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep class com.bsplan.app.LegacyNamespaceWorkerFactory { *; }
-keep class com.bsplan.app.export.DailyNoteWorker { *; }
-keep class com.bsplan.app.notifications.DueDateNotificationWorker { *; }
-keep class com.bsplan.app.notifications.EventNotificationWorker { *; }
-keep class com.bsplan.app.notifications.EventReminderWorker { *; }
-keep class com.bsplan.app.notifications.NotificationRescheduleWorker { *; }
-keep class com.bsplan.app.ocr.semantic.EventSemanticIndexingWorker { *; }
-keep class com.bsplan.app.sleepscreen.SleepAgendaWorker { *; }
-keep class com.bsplan.app.sync.BackgroundSyncWorker { *; }
-keep class com.bsplan.app.sync.DriveAutoBackupWorker { *; }
-keep class com.bsplan.app.sync.SyncWorker { *; }

#==============================================================================
# MANIFEST COMPONENTS - Instantiated by Android framework via reflection
#==============================================================================
-keep class com.bsplan.app.BSPlanApp { *; }
-keep class com.bsplan.app.notifications.BootReceiver { *; }
-keep class com.bsplan.app.notifications.DueDateAlarmReceiver { *; }
-keep class com.bsplan.app.notifications.EventAlarmReceiver { *; }
-keep class com.bsplan.app.notifications.TimeZoneChangeReceiver { *; }
-keep class com.bsplan.app.update.AppUpdateResultReceiver { *; }
-keep class com.bsplan.app.share.TasksFeedProvider { *; }
-keep class com.bsplan.app.editor.utils.Provider { *; }

#==============================================================================
# GOOGLE CALENDAR, DRIVE & TASKS APIs
#==============================================================================
# Google HTTP/API client models use @Key reflection; Play Services / Auth ship consumer rules.
-keep class com.google.api.** { *; }
-keep class com.google.api.client.** { *; }
-keep class com.google.api.services.calendar.** { *; }
-keep class com.google.api.services.drive.** { *; }
-keep class com.google.api.services.tasks.** { *; }
-keep class com.google.http.** { *; }
-dontwarn com.google.api.client.extensions.android.**
-dontwarn com.google.api.client.googleapis.**

#==============================================================================
# RXJAVA (used by Onyx SDK; rxjava consumer rules handle warnings)
#==============================================================================
-dontwarn io.reactivex.**

#==============================================================================
# KOTLIN COROUTINES
#==============================================================================
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-keepclassmembers class kotlinx.coroutines.** {
    volatile <fields>;
}

#==============================================================================
# JETPACK COMPOSE & GENERAL KOTLIN
#==============================================================================
# Compose AARs ship their own consumer ProGuard rules (no blanket keep; lets R8 shake unused icons/widgets)
-dontwarn androidx.compose.**
-keep class kotlin.Metadata { *; }
-dontwarn kotlin.**
-keepclassmembers class **$WhenMappings {
    <fields>;
}
-keepclassmembers class kotlin.Metadata {
    public <methods>;
}

#==============================================================================
# LZ4 COMPRESSION - Used by SB1 stroke encoding
#==============================================================================
# LZ4Factory uses reflection to discover Java compressor/decompressor implementations
-keep class net.jpountz.lz4.** { *; }
-keep class net.jpountz.xxhash.** { *; }

#==============================================================================
# LOG STRIPPING - Remove verbose/debug logs in release builds
#==============================================================================
-assumenosideeffects class android.util.Log {
    public static int d(...);
    public static int v(...);
}

#==============================================================================
# SUPPRESS SCOPED OPTIONAL DEPENDENCY WARNINGS
#==============================================================================
-dontwarn org.joda.convert.**
-dontwarn javax.annotation.**
-dontwarn org.codehaus.mojo.animal_sniffer.**
-dontwarn sun.misc.Unsafe
-dontwarn com.google.auto.value.**
-dontwarn io.opentelemetry.**
-dontwarn java.lang.reflect.AnnotatedType
-dontwarn org.slf4j.impl.StaticLoggerBinder
-dontwarn org.slf4j.impl.StaticMDCBinder
-dontwarn org.slf4j.impl.StaticMarkerBinder

# Onyx SDK 1.5.8 optional references retained by the SDK keep rule above.
-dontwarn com.alibaba.fastjson.JSONArray
-dontwarn com.alibaba.fastjson.JSONObject
-dontwarn com.onyx.android.sdk.BR
-dontwarn javax.naming.InvalidNameException
-dontwarn javax.naming.NamingException
-dontwarn javax.naming.directory.Attribute
-dontwarn javax.naming.directory.Attributes
-dontwarn javax.naming.ldap.LdapName
-dontwarn javax.naming.ldap.Rdn
-dontwarn org.ietf.jgss.GSSContext
-dontwarn org.ietf.jgss.GSSCredential
-dontwarn org.ietf.jgss.GSSException
-dontwarn org.ietf.jgss.GSSManager
-dontwarn org.ietf.jgss.GSSName
-dontwarn org.ietf.jgss.Oid

#==============================================================================
# APACHE HTTP LEGACY - Shared library loaded from tablet system JAR
#==============================================================================
# The merged manifest declares org.apache.http.legacy as a shared library, so at
# runtime those class names load from the system JAR, not the APK. Keeping them
# whole prevents R8 from merging unrelated classes (e.g. ML Kit Digital Ink)
# into org.apache.http.impl.auth.BasicSchemeFactory and crashing on startup.
-keep class org.apache.http.** { *; }
-keep interface org.apache.http.** { *; }

# Safe shrinking: strip unused code and resources without renaming classes or
# reflection-accessed fields, and keep on-device crash traces readable.
-dontobfuscate
