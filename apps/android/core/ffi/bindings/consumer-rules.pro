# SPDX-License-Identifier: MPL-2.0

-keepattributes RuntimeVisibleAnnotations,AnnotationDefault
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-keep class dev.po4yka.pact.core.ffi.generated.** { *; }

# JNA refers to desktop classes that Android does not have.
-dontwarn java.awt.**
