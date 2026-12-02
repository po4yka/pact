// SPDX-License-Identifier: MPL-2.0

//! These tests use real SQLite and the shipping AEAD. A file-backed test
//! provider stands in for hardware, so a child process can exit between stores.

use std::error::Error;
use std::fs::{self, OpenOptions};
use std::io::Write;
use std::path::{Path, PathBuf};
use std::process::Command;
use std::sync::Arc;

use super::Vault;
use pact_crypto::provider::{EntropyProvider, PlatformSecureStorage, ProviderResult};
use pact_crypto::secret::SecretBytes;
use pact_crypto::secure_storage::{AccessPolicy, ProtectionLevel, SecretItem};
use pact_crypto::vault::SystemEntropy;
use pact_types::ErrorCategory;
use rusqlite::Connection;

type TestResult = Result<(), Box<dyn Error>>;

struct Directory(PathBuf);
impl Directory {
    fn new() -> Result<Self, Box<dyn Error>> {
        let mut id = [0; 8];
        SystemEntropy.fill(&mut id)?;
        let path =
            std::env::temp_dir().join(format!("pact-vault-recovery-{:x}", u64::from_be_bytes(id)));
        fs::create_dir(&path)?;
        Ok(Self(path))
    }
}
impl Drop for Directory {
    fn drop(&mut self) {
        let _removed = fs::remove_dir_all(&self.0);
    }
}

struct TestSlots {
    root: PathBuf,
    fault: String,
    on_open: Option<Box<dyn Fn(SecretItem) + Send + Sync>>,
}
impl TestSlots {
    fn path(&self, item: SecretItem) -> PathBuf {
        self.root.join(match item {
            SecretItem::VaultDekA => "test-key-a",
            SecretItem::VaultDekB => "test-key-b",
            SecretItem::RecipientSeedA => "test-seed-a",
            SecretItem::RecipientSeedB => "test-seed-b",
            SecretItem::StorageProbe => "test-probe",
        })
    }
}
impl PlatformSecureStorage for TestSlots {
    fn contains(&self, item: SecretItem) -> ProviderResult<bool> {
        self.path(item)
            .try_exists()
            .map_err(|_| ErrorCategory::StorageFailure)
    }
    fn protect(
        &self,
        item: SecretItem,
        policy: AccessPolicy,
        secret: &SecretBytes,
    ) -> ProviderResult<ProtectionLevel> {
        assert_eq!(policy, AccessPolicy::UserPresence);
        let mut f = OpenOptions::new()
            .write(true)
            .create_new(true)
            .open(self.path(item))
            .map_err(|_| ErrorCategory::StorageFailure)?;
        f.write_all(secret.expose_secret())
            .and_then(|()| f.sync_all())
            .map_err(|_| ErrorCategory::StorageFailure)?;
        if item == SecretItem::VaultDekB && self.fault == "before-commit" {
            stop_child(71);
        }
        if item == SecretItem::VaultDekA && self.fault == "setup" {
            stop_child(73);
        }
        Ok(ProtectionLevel::TrustedEnvironment)
    }
    fn open(&self, item: SecretItem, policy: AccessPolicy) -> ProviderResult<Option<SecretBytes>> {
        assert_eq!(policy, AccessPolicy::UserPresence);
        assert_ne!(self.fault, "must-not-open");
        if let Some(callback) = &self.on_open {
            callback(item);
        }
        match fs::read(self.path(item)) {
            Ok(bytes) => Ok(Some(SecretBytes::from_vec(bytes)?)),
            Err(e) if e.kind() == std::io::ErrorKind::NotFound => Ok(None),
            Err(_) => Err(ErrorCategory::StorageFailure),
        }
    }
    fn delete(&self, item: SecretItem) -> ProviderResult<()> {
        if self.fault == "after-commit" && item == SecretItem::VaultDekA {
            stop_child(72);
        }
        match fs::remove_file(self.path(item)) {
            Ok(()) => Ok(()),
            Err(e) if e.kind() == std::io::ErrorKind::NotFound => Ok(()),
            Err(_) => Err(ErrorCategory::StorageFailure),
        }
    }
}

fn vault(dir: &Path, fault: &str) -> Vault {
    Vault::new(
        dir.to_owned(),
        Arc::new(TestSlots {
            root: dir.to_owned(),
            fault: fault.to_owned(),
            on_open: None,
        }),
        Box::new(|| Ok(())),
    )
}

#[test]
fn opens_and_rotates_real_ciphertexts_without_storing_the_seed_or_name() -> TestResult {
    let dir = Directory::new()?;
    let core = vault(&dir.0, "");
    assert_eq!(core.create()?.key_generation, 1);
    let label = "private name for rotation";
    assert_eq!(core.set_label(label)?.label, label);
    let seed = fs::read(dir.0.join("test-seed-a"))?;
    let old = fs::read(dir.0.join("test-key-a"))?;
    assert_eq!(core.rotate()?.key_generation, 2);
    assert!(!dir.0.join("test-key-a").try_exists()?);
    assert_ne!(fs::read(dir.0.join("test-key-b"))?, old);
    let db = fs::read(dir.0.join("vault.sqlite3"))?;
    for secret in [seed.as_slice(), old.as_slice(), label.as_bytes()] {
        assert!(!db.windows(secret.len()).any(|w| w == secret));
    }
    core.lock()?;
    assert!(matches!(core.verify_seed(), Err(ErrorCategory::Locked)));
    assert!(matches!(core.unlock(), Err(ErrorCategory::Locked)));
    let reopened = vault(&dir.0, "");
    assert_eq!(reopened.unlock()?.label, label);
    assert_eq!(reopened.verify_seed()?.key_generation, 2);
    assert_eq!(reopened.rotate()?.key_generation, 3);
    assert!(!dir.0.join("test-key-b").try_exists()?);
    fs::write(dir.0.join("test-seed-a"), [23; 32])?;
    assert!(matches!(
        reopened.verify_seed(),
        Err(ErrorCategory::InvalidEvidence)
    ));
    Ok(())
}

#[test]
fn interrupted_setup_and_both_sides_of_commit_recover() -> TestResult {
    for (fault, code, generation) in [
        ("setup", 73, 1),
        ("before-commit", 71, 1),
        ("mid-transaction", 74, 1),
        ("after-commit", 72, 2),
    ] {
        let dir = Directory::new()?;
        if fault != "setup" {
            let core = vault(&dir.0, "");
            core.create()?;
            core.set_label("survives process death")?;
        }
        let status = Command::new(std::env::current_exe()?)
            .args(["--exact", "controller::tests::child_process"])
            .env("PACT_TEST_VAULT_DIR", &dir.0)
            .env("PACT_TEST_VAULT_FAULT", fault)
            .status()?;
        assert_eq!(status.code(), Some(code));
        let restarted = vault(&dir.0, "");
        let status = if fault == "setup" {
            restarted.create()?
        } else {
            restarted.unlock()?
        };
        assert_eq!(status.key_generation, generation);
        if fault != "setup" {
            assert_eq!(status.label, "survives process death");
        }
        restarted.verify_seed()?;
        assert_eq!(dir.0.join("test-key-b").try_exists()?, generation == 2);
        assert_eq!(dir.0.join("test-key-a").try_exists()?, generation == 1);
    }
    Ok(())
}

#[test]
#[expect(
    clippy::disallowed_methods,
    reason = "Only the test child reads its fault and private test directory from its parent."
)]
fn child_process() -> TestResult {
    let Some(dir) = std::env::var_os("PACT_TEST_VAULT_DIR") else {
        return Ok(());
    };
    let fault = std::env::var("PACT_TEST_VAULT_FAULT")?;
    let mut core = vault(Path::new(&dir), &fault);
    if fault == "mid-transaction" {
        core.rng = Box::new(StopAtSecondNonce::default());
    }
    if fault == "setup" {
        core.create()?;
    } else {
        core.unlock()?;
        core.rotate()?;
    }
    Err("the process did not reach its injection point".into())
}

#[test]
fn corrupt_data_never_authorizes_cleanup_or_a_new_identity() -> TestResult {
    let dir = Directory::new()?;
    vault(&dir.0, "").create()?;
    fs::write(dir.0.join("test-key-b"), [17; 32])?;
    let path = dir.0.join("vault.sqlite3");
    let db = Connection::open(&path)?;
    db.execute(
        "UPDATE records SET sealed=zeroblob(length(sealed)) WHERE id=(SELECT min(id) FROM records)",
        [],
    )?;
    drop(db);
    assert!(vault(&dir.0, "").unlock().is_err());
    assert!(dir.0.join("test-key-a").try_exists()? && dir.0.join("test-key-b").try_exists()?);
    fs::remove_file(path)?;
    assert!(vault(&dir.0, "").create().is_err());
    assert!(dir.0.join("test-seed-a").try_exists()?);
    Ok(())
}

#[expect(
    clippy::disallowed_methods,
    reason = "The recovery test must stop the child without running destructors."
)]
fn stop_child(code: i32) -> ! {
    std::process::exit(code)
}

#[derive(Default)]
struct StopAtSecondNonce(std::sync::atomic::AtomicUsize);
impl EntropyProvider for StopAtSecondNonce {
    fn fill(&self, destination: &mut [u8]) -> ProviderResult<()> {
        if destination.len() == 24 && self.0.fetch_add(1, std::sync::atomic::Ordering::Relaxed) == 1
        {
            stop_child(74);
        }
        SystemEntropy.fill(destination)
    }
}

#[test]
fn setup_inventory_does_not_open_an_orphan_seed() -> TestResult {
    let dir = Directory::new()?;
    let seed_path = dir.0.join("test-seed-a");
    fs::write(&seed_path, [7; 32])?;
    assert!(matches!(
        vault(&dir.0, "must-not-open").create(),
        Err(ErrorCategory::StorageFailure)
    ));
    assert!(seed_path.try_exists()?);
    Ok(())
}

#[test]
fn a_lock_during_a_seed_prompt_rejects_its_result() -> TestResult {
    use std::sync::Barrier;
    let dir = Directory::new()?;
    vault(&dir.0, "").create()?;
    let started = Arc::new(Barrier::new(2));
    let resume = Arc::new(Barrier::new(2));
    let on_open = {
        let started = Arc::clone(&started);
        let resume = Arc::clone(&resume);
        move |item| {
            if item == SecretItem::RecipientSeedA {
                started.wait();
                resume.wait();
            }
        }
    };
    let slots = TestSlots {
        root: dir.0.clone(),
        fault: String::new(),
        on_open: Some(Box::new(on_open)),
    };
    let core = Arc::new(Vault::new(
        dir.0.clone(),
        Arc::new(slots),
        Box::new(|| Ok(())),
    ));
    core.unlock()?;
    let task = {
        let core = Arc::clone(&core);
        std::thread::spawn(move || core.verify_seed())
    };
    started.wait();
    core.lock()?;
    resume.wait();
    assert!(matches!(
        task.join().unwrap(),
        Err(ErrorCategory::Cancelled)
    ));
    Ok(())
}
