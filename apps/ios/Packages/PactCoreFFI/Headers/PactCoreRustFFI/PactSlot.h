// SPDX-License-Identifier: MPL-2.0

#pragma once
#include <stdint.h>

// Synchronous storage callbacks only. See ARCHITECTURE §15.3.
// The caller owns the 32-byte buffer. Neither call retains the pointer.
int32_t pact_slot_read_v1(uint64_t transfer, void * _Nullable dest, uint32_t size);
int32_t pact_slot_write_v1(uint64_t transfer, const void * _Nullable source, uint32_t size);
