# R8 Full Mode rules for CollageWorkspace Android 17 client.
# Keep kotlinx.serialization serializers automatically generated at compile time.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt

# Preserve JNI bridge class & native method signature for libflm_mozjpeg.so
-keep class local.collage.workspace.jpegencoding.MozJpegNative {
    native <methods>;
}
