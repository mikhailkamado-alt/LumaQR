# The local R8 build has no AGP-generated manifest keep rules.
-keep,allowoptimization public class app.luma.qr.MainActivity { public <init>(); }
-keep,allowoptimization public class app.luma.qr.PngProvider { public <init>(); }
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# EnumMap and QR encodings rely on the enum API even when no direct callers remain.
-keepclassmembers enum com.google.zxing.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
