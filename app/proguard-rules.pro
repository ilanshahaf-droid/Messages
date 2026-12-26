# Shrinking (R8) for the published APK.
# Enum names are saved in settings (sender types, badge categories, default folder "cat:NAME"),
# so they must not be renamed between versions.
-keepclassmembers enum com.ilan.** { <fields>; public static **[] values(); public static ** valueOf(java.lang.String); }
-keepnames enum com.ilan.**
# Vendored AOSP MMS PDU code: kept whole (small, and safest for binary parsing).
-keep class com.ilan.mms.** { *; }
-dontwarn com.ilan.mms.**
