// SPDX-License-Identifier: MPL-2.0

//! Single-use transfers on the synchronous callback thread. No native pointer
//! escapes either C call. See ARCHITECTURE §15.3 for the caller contract.

use std::cell::Cell;
use std::sync::atomic::{AtomicU64, Ordering};

use pact_crypto::secret::SecretBytes;
use pact_crypto::secure_storage::SecretItem;

use super::{PactError, ProtectionLevel};
use crate::boundary::guard;

/// Rust sets the length of each transfer from the typed item
/// ([`SecretItem::value_len`]). The native side never chooses it.
enum State {
    Sending(SecretBytes),
    Sent,
    /// Waits for exactly this many bytes.
    Waiting(usize),
    Received(SecretBytes),
    Failed,
}

static NEXT: AtomicU64 = AtomicU64::new(1);
thread_local! {
    static SLOT: Cell<Option<(u64, State)>> = const { Cell::new(None) };
}

struct Scope;

impl Drop for Scope {
    fn drop(&mut self) {
        SLOT.take();
    }
}

fn during<T>(
    initial: State,
    callback: impl FnOnce(u64) -> Result<T, PactError>,
) -> Result<(T, State), PactError> {
    // Relaxed suffices for unique numbers. SLOT is thread-local and the
    // counter does not publish any data to another thread.
    let id = NEXT
        .try_update(Ordering::Relaxed, Ordering::Relaxed, |n| n.checked_add(1))
        .map_err(|_| PactError::InternalFailure)?;
    if let Some(active) = SLOT.replace(Some((id, initial))) {
        SLOT.set(Some(active));
        return Err(PactError::StaleState);
    }
    let _scope = Scope;
    let result = callback(id)?;
    match SLOT.take() {
        Some((current, state)) if current == id => Ok((result, state)),
        _ => Err(PactError::StorageFailure),
    }
}

pub(super) fn protect(
    item: SecretItem,
    secret: &SecretBytes,
    callback: impl FnOnce(u64) -> Result<ProtectionLevel, PactError>,
) -> Result<ProtectionLevel, PactError> {
    if secret.len() != item.value_len() {
        return Err(PactError::MalformedInput);
    }
    let mut copy = SecretBytes::zeroed(item.value_len())?;
    copy.expose_secret_mut()
        .copy_from_slice(secret.expose_secret());
    match during(State::Sending(copy), callback)? {
        (level, State::Sent) => Ok(level),
        _ => Err(PactError::StorageFailure),
    }
}

pub(super) fn open(
    item: SecretItem,
    callback: impl FnOnce(u64) -> Result<bool, PactError>,
) -> Result<Option<SecretBytes>, PactError> {
    match during(State::Waiting(item.value_len()), callback)? {
        (false, State::Waiting(_)) => Ok(None),
        (true, State::Received(bytes)) => Ok(Some(bytes)),
        _ => Err(PactError::StorageFailure),
    }
}

fn exchange(
    id: u64,
    copy: impl FnOnce(State) -> Result<State, PactError>,
) -> Result<(), PactError> {
    let (current, state) = SLOT.take().ok_or(PactError::StorageFailure)?;
    if id != current {
        SLOT.set(Some((current, state)));
        return Err(PactError::StorageFailure);
    }
    // A bad or repeated call invalidates this transfer even if the adapter
    // ignores the error. Another thread or an expired ID cannot disturb it.
    SLOT.set(Some((id, State::Failed)));
    SLOT.set(Some((id, copy(state)?)));
    Ok(())
}

fn status(result: Result<(), PactError>) -> i32 {
    match result {
        Ok(()) => 0,
        Err(PactError::InternalFailure) => 2,
        Err(_) => 1,
    }
}

/// Copies one outgoing slot to the adapter.
///
/// # Safety
///
/// If `dest` is not null and `size` is the expected length of the transfer,
/// `dest` MUST point to `size` writable bytes that do not overlap the slot
/// buffer of the transfer and that no other code reads or writes until this
/// call returns. Rust checks `id`, the direction of the transfer, the null
/// pointer and `size`. It cannot check that the range is valid.
///
/// This crate alone defines this versioned C symbol.
#[expect(unsafe_code, reason = "Bounded native destination in the storage ABI.")]
#[unsafe(no_mangle)]
unsafe extern "C" fn pact_slot_read_v1(id: u64, dest: *mut u8, size: u32) -> i32 {
    status(guard(|| {
        exchange(id, |state| {
            let State::Sending(bytes) = state else {
                return Err(PactError::StorageFailure);
            };
            let len = bytes.len();
            if dest.is_null() || usize::try_from(size) != Ok(len) {
                return Err(PactError::StorageFailure);
            }
            // SAFETY: the conditions of `copy_nonoverlapping`:
            // - Source: `protect` made `bytes` with exactly the length of the
            //   item, `len`, of initialized bytes, and this closure owns it.
            // - Destination: `dest` is not null and `size` equals `len`, as
            //   checked above. That it points to `size` writable bytes is the
            //   C contract in `# Safety`.
            // - No overlap: `bytes` is the slot buffer of this transfer, which
            //   the C contract in `# Safety` excludes.
            // - Alignment: `u8` needs alignment 1, which each pointer has.
            // On success the closure stores `Sent`, so a second call with
            // this `id` fails at the `Sending` match and does not copy again.
            unsafe {
                std::ptr::copy_nonoverlapping(bytes.expose_secret().as_ptr(), dest, len);
            }
            Ok(State::Sent)
        })
    }))
}

/// Takes one incoming slot from the adapter.
///
/// # Safety
///
/// If `source` is not null and `size` is the expected length of the
/// transfer, `source` MUST point to `size` initialized, readable bytes that
/// no other code writes until this call returns. Rust checks `id`, the direction of the transfer, the null pointer
/// and `size`. It cannot check that the range is valid.
///
/// This crate alone defines this versioned C symbol.
#[expect(unsafe_code, reason = "Bounded native source in the storage ABI.")]
#[unsafe(no_mangle)]
unsafe extern "C" fn pact_slot_write_v1(id: u64, source: *const u8, size: u32) -> i32 {
    status(guard(|| {
        exchange(id, |state| {
            let State::Waiting(len) = state else {
                return Err(PactError::StorageFailure);
            };
            if source.is_null() || usize::try_from(size) != Ok(len) {
                return Err(PactError::StorageFailure);
            }
            let mut bytes = SecretBytes::zeroed(len)?;
            // SAFETY: the conditions of `copy_nonoverlapping`:
            // - Source: `source` is not null and `size` equals `len`, the
            //   length that Rust set for the item, as checked above. That it
            //   points to `size` initialized bytes is the C contract in
            //   `# Safety`.
            // - Destination: `bytes` is a new Rust allocation of exactly
            //   `len` writable bytes.
            // - No overlap: `bytes` is new, so the native range does not
            //   contain it.
            // - Alignment: `u8` needs alignment 1, which each pointer has.
            // On success the closure stores `Received`, so a second call with
            // this `id` fails at the `Waiting` check and does not copy again.
            unsafe {
                std::ptr::copy_nonoverlapping(source, bytes.expose_secret_mut().as_mut_ptr(), len);
            }
            Ok(State::Received(bytes))
        })
    }))
}

#[cfg(test)]
pub(super) mod tests;
