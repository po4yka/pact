// SPDX-License-Identifier: MPL-2.0

#pragma once
#include <sys/mman.h>
#include <sys/types.h>

/// Swift cannot call shm_open, because it is variadic. This is the only C code of the app.
static inline int pact_shm_open(const char * _Nonnull name, int flags, mode_t mode) {
    return shm_open(name, flags, mode);
}
