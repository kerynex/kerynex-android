-keep class io.github.kerynex.android.core.KerynexNative { *; }
# Rust returns error codes by enum name.
-keep enum io.github.kerynex.android.core.CoreCode { *; }
-keepnames class io.github.kerynex.android.service.**
