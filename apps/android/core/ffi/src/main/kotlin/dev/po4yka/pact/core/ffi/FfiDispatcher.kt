// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.core.ffi

import javax.inject.Qualifier

/**
 * The dispatcher that runs the blocking calls into the Rust core. This module owns it
 * (docs/PLATFORM-STACK.md §3.3).
 */
@Qualifier @Retention(AnnotationRetention.BINARY) public annotation class FfiDispatcher
