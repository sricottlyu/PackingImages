# 保留 ExifInterface 与 FileProvider 正常运行所需的元数据
-keep class androidx.core.content.FileProvider { *; }
-keep class androidx.exifinterface.media.ExifInterface { *; }
-dontwarn okio.**
