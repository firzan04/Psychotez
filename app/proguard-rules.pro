# Room, Hilt, WorkManager, OkHttp, Media3 and kotlinx.serialization bring their own rules.

# Called by name from C++ (llama_evaluator_jni.cpp and sherpa_bridge_jni.cpp).
-keep interface com.assessforge.proedge.core.nativeai.TextListener { *; }
-keep interface com.assessforge.proedge.core.nativeai.ChunkListener { *; }
-keepclassmembers class * implements com.assessforge.proedge.core.nativeai.TextListener { boolean onText(byte[]); }
-keepclassmembers class * implements com.assessforge.proedge.core.nativeai.ChunkListener { boolean onChunk(float[]); }

# C++ finds these functions by the full name of their class.
-keepclasseswithmembers,includedescriptorclasses class com.assessforge.proedge.core.nativeai.** { native <methods>; }

# The text recognition reports its progress to this function, by name.
-keepclassmembers class com.googlecode.tesseract.android.TessBaseAPI { void onProgressValues(...); }

# Unfinished downloads are stored with the class name of their worker. A renamed class could not be found after an update.
-keepnames class * extends androidx.work.ListenableWorker

# Readable crash reports. The mapping file of each build turns the rest back into names.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Only used by commons-compress for formats that this app does not open.
-dontwarn org.tukaani.xz.**
-dontwarn com.github.luben.zstd.**
-dontwarn org.brotli.dec.**
-dontwarn org.objectweb.asm.**
