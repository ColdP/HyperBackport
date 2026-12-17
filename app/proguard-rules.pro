-keep class btm.m.hyperbackport.HyperSystemUiModule { *; }
-keep class btm.m.hyperbackport.ScreenRecorderModule { *; }
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# AppMochiTheme always supplies MIUIX colors. Only Mochi's unused default
# generator references the old MaterialKolor 4.x package (MIUIX uses 6.x).
-dontwarn com.materialkolor.scheme.DynamicScheme
-dontwarn com.materialkolor.scheme.DynamicScheme$Platform
