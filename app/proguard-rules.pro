# The app's code is public, and crash traces in the log are only useful with its real names and lines.
# Names inside the libraries are shortened. Each release has the file to read them, mapping.txt.gz.
-keep,allowshrinking,allowoptimization class com.arvqa.novelreader.** { *; }
-keepattributes SourceFile,LineNumberTable

# A book's pages call these by name.
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Readium's one call into kotlin-reflect, which is left out of the app, is never reached.
-dontwarn kotlin.reflect.jvm.**
