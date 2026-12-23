# Focus Garden release rules for R8 (full mode, AGP 8.11).
#
# This file holds no -keep rule on purpose. Every library that needs one ships it, and R8 merges
# those rules automatically. FG-07 checked each one against the release build output
# (app/build/outputs/mapping/release/configuration.txt, seeds.txt and mapping.txt):
#
# - Room 2.8.5 (room-runtime consumer rules): -keep class * extends androidx.room.RoomDatabase
#   { void <init>(); }. Room finds FocusDatabase_Impl by name through reflection; seeds.txt keeps
#   org.synchz.focusgarden.core.data.room.FocusDatabase_Impl and its no-argument constructor.
#   DAOs and entities are reached from generated code only, so they need no rule.
# - Hilt 2.57.2 (hilt-android consumer rules, plus rules that Dagger's KSP processor generates
#   into each feature module's consumer rules): -keep,allowobfuscation,allowshrinking for every
#   @HiltViewModel class. The ViewModel map keys are @LazyClassKey strings that R8 rewrites to the
#   obfuscated class name, so names and keys stay in step.
# - Compose BOM 2025.11.01 (runtime, ui, foundation, material3 consumer rules).
# - kotlinx-coroutines 1.10.2 (META-INF/com.android.tools/r8/coroutines.pro inside the jar).
# - The application, activity, provider, service and receiver classes are kept by the rules
#   aapt2 writes from the merged manifest.
#
# Do not add a blanket rule such as -keep class org.synchz.focusgarden.** { *; } or
# -dontobfuscate: they hide the defect instead of fixing it. If R8 reports a missing class, read
# app/build/outputs/mapping/release/missing_rules.txt and add the narrowest -keep or -dontwarn
# with a comment naming the library and the reason. ReleaseHardeningTest enforces this.

# Keep file and line numbers so a release stack trace can be retraced with mapping.txt, and hide
# the original source file names.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
