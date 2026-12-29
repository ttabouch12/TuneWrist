# libadb-android looks Conscrypt up by name.
-keep class org.conscrypt.OpenSSLProvider { <init>(); }
-keep class org.conscrypt.Conscrypt { public static byte[] exportKeyingMaterial(...); }
-dontwarn org.conscrypt.**
-dontwarn com.android.org.conscrypt.**
-dontwarn org.apache.harmony.xnet.provider.jsse.**
