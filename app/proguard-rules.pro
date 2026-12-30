# Preserve the Java Lite entry points checked in optimized APKs and bundles.
# The Lite runtime also resolves message fields from generated schema strings.
-keep class * extends com.google.protobuf.GeneratedMessageLite {
    <fields>;
    public static *** getDefaultInstance();
}
