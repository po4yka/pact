# SPDX-License-Identifier: MPL-2.0

# The generated UniFFI bindings call the Rust core through JNA. JNA finds
# structures, callbacks, and library methods by reflection, so R8 MUST keep
# their names and members (docs/PLATFORM-STACK.md §3.2).
-keepattributes RuntimeVisibleAnnotations,AnnotationDefault
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-keep class dev.po4yka.pact.core.ffi.generated.** { *; }

# JNA refers to desktop classes that Android does not have.
-dontwarn java.awt.**
