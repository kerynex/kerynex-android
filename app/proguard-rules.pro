# Connect's Java Lite adapter looks up getDefaultInstance() by name.
# The Lite runtime also resolves message fields from generated schema strings.
-keep class * extends com.google.protobuf.GeneratedMessageLite {
    <fields>;
    public static *** getDefaultInstance();
}
