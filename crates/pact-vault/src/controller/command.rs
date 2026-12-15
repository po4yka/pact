// SPDX-License-Identifier: MPL-2.0

use super::{Bootstrap, ErrorCategory, Operation, Result, SecretBytes, Vault, slot};
use std::sync::Arc;
use std::thread::{ThreadId, current};

pub(super) struct Command {
    owner: Option<ThreadId>,
    key: Option<BoundKey>,
}

impl Command {
    pub(super) fn invalidate(&mut self) {
        self.key = None;
        self.owner = None;
    }
}

struct BoundKey {
    vault: [u8; 32],
    generation: u64,
    salt: [u8; 32],
    dek: Arc<SecretBytes>,
}

struct Scope<'a>(&'a Vault);

impl Drop for Scope<'_> {
    fn drop(&mut self) {
        if let Ok(mut state) = self.0.state() {
            state.command = None;
        }
    }
}

impl Vault {
    /// Authorizes the admission record reads and commit of one synchronous Stage B call.
    /// The first read or commit opens the protected DEK. Each access verifies the snapshot.
    ///
    /// # Errors
    /// Rejects nested or concurrent calls and a retired controller.
    pub fn with_admission_command<T, E: From<ErrorCategory>>(
        &self,
        run: impl FnOnce() -> std::result::Result<T, E>,
    ) -> std::result::Result<T, E> {
        {
            let mut state = self.state()?;
            if self.trial_retired() {
                return Err(ErrorCategory::Locked.into());
            }
            if state.command.is_some() || state.operation.is_some() {
                return Err(ErrorCategory::StaleState.into());
            }
            state.command = Some(Command {
                owner: Some(current().id()),
                key: None,
            });
        }
        let _scope = Scope(self);
        run()
    }
}

impl Operation<'_> {
    pub(super) fn admission_key(&self, boot: &Bootstrap) -> Result<Arc<SecretBytes>> {
        {
            let state = self.guard()?;
            if let Some(command) = &state.command {
                if command.owner != Some(current().id()) {
                    return Err(ErrorCategory::StaleState);
                }
                if let Some(key) = &command.key {
                    if key.vault != boot.vault
                        || key.generation != boot.generation
                        || key.salt != boot.salt
                    {
                        return Err(ErrorCategory::StaleState);
                    }
                    return Ok(Arc::clone(&key.dek));
                }
            }
        }
        let dek = Arc::new(self.required(slot(boot.generation))?);
        if let Some(command) = &mut self.guard()?.command {
            command.key = Some(BoundKey {
                vault: boot.vault,
                generation: boot.generation,
                salt: boot.salt,
                dek: Arc::clone(&dek),
            });
        }
        Ok(dek)
    }
}
