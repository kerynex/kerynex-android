# Preserve the Java Lite entry points checked in optimized APKs and bundles.
# The Lite runtime also resolves message fields from generated schema strings.
-keep class * extends com.google.protobuf.GeneratedMessageLite {
    <fields>;
    public static *** getDefaultInstance();
}

# Markwon checks for these optional decoders before registering them.
-dontwarn com.caverock.androidsvg.SVG
-dontwarn com.caverock.androidsvg.SVGParseException
-dontwarn pl.droidsonroids.gif.GifDrawable
