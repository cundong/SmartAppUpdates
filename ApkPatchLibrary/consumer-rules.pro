# The native entry point is resolved by its Java class and method names.
-keep class com.cundong.utils.PatchUtils {
    public static native int patch(java.lang.String, java.lang.String, java.lang.String);
}
