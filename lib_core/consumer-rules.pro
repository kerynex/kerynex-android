-keep class io.github.kerynex.android.core.KerynexNative { *; }
# Rust returns error codes by enum name.
-keep enum io.github.kerynex.android.core.CoreCode { *; }
-keep enum io.github.kerynex.android.core.BusinessError { *; }
-keepnames class io.github.kerynex.android.service.**
