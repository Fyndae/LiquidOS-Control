# LiquidOS Control v9.0 — R8 Optimization & Shrinking Rules
# Strip unused Compose / MIUIX / Material Icons / AndroidX library bloat
# while preserving 100% of Xposed module entrypoints, service bridges, and our code unobfuscated.

-dontobfuscate
-optimizationpasses 5

# Keep all LiquidOS Control classes, Xposed hooks, inner classes, and Compose UI intact
-keep class io.liquidos.control.** { *; }
-keepclassmembers class io.liquidos.control.** { *; }

# Keep libxposed API, interface, and ContentProvider service bridge intact
-keep class io.github.libxposed.** { *; }
-keep interface io.github.libxposed.** { *; }
-dontwarn io.github.libxposed.**

# Allow hidden Android framework stubs (CompositionSamplingListener, SurfaceControl, etc.)
-dontwarn android.**
-dontwarn com.android.**

# Preserve Compose / Backdrop / MIUIX runtime reflection & annotations
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,SourceFile,LineNumberTable
-dontwarn org.jetbrains.skia.**
-dontwarn kotlinx.Parcelize
