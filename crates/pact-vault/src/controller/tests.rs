// SPDX-License-Identifier: MPL-2.0

//! These tests use real SQLite and the shipping AEAD. A file-backed test
//! provider stands in for hardware, so a child process can exit between stores.

use std::cell::RefCell;
use std::error::Error;
use std::fs::{self, OpenOptions};
use std::io::Write;
use std::path::{Path, PathBuf};
use std::process::Command;
use std::rc::{Rc, Weak};
use std::sync::{Arc, Mutex, PoisonError, RwLock, RwLockReadGuard};

use super::Vault;
use pact_crypto::provider::{EntropyProvider, PlatformSecureStorage, ProviderResult};
use pact_crypto::secret::SecretBytes;
use pact_crypto::secure_storage::{AccessPolicy, CheckedStorage, ProtectionLevel, SecretItem};
use pact_crypto::vault::SystemEntropy;
use pact_types::ErrorCategory;
use rusqlite::Connection;

type TestResult = Result<(), Box<dyn Error>>;

/// A spawned child briefly shares every open file of this process, the lock file of another
/// test's lease included. Thus a test that spawns children runs while no other test has a
/// directory, else that test can find its own vault busy.
static SPAWN: RwLock<()> = RwLock::new(());

thread_local! {
    /// The read guard that the directories of this thread share. A second read lock on one
    /// thread can deadlock behind a waiting writer.
    static SHARED: RefCell<Weak<RwLockReadGuard<'static, ()>>> = const { RefCell::new(Weak::new()) };
}

struct Directory(PathBuf, Option<Rc<RwLockReadGuard<'static, ()>>>);
impl Directory {
    fn new() -> Result<Self, Box<dyn Error>> {
        let shared = SHARED.with(|held| {
            let existing = held.borrow().upgrade();
            existing.unwrap_or_else(|| {
                let guard = Rc::new(SPAWN.read().unwrap_or_else(PoisonError::into_inner));
                *held.borrow_mut() = Rc::downgrade(&guard);
                guard
            })
        });
        let mut directory = Self::unshared()?;
        directory.1 = Some(shared);
        Ok(directory)
    }

    /// Only for a test that holds `SPAWN` exclusively.
    fn unshared() -> Result<Self, Box<dyn Error>> {
        let mut id = [0; 8];
        SystemEntropy.fill(&mut id)?;
        let path =
            std::env::temp_dir().join(format!("pact-vault-recovery-{:x}", u64::from_be_bytes(id)));
        fs::create_dir(&path)?;
        Ok(Self(path, None))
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
            SecretItem::VaultAnchorA => "test-anchor-a",
            SecretItem::VaultAnchorB => "test-anchor-b",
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
        assert!(item.accepts(policy) && item != SecretItem::StorageProbe);
        if self.fault == "before-anchor" && matches!(item, SecretItem::VaultAnchorA) {
            stop_child(75);
        }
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
        assert!(item.accepts(policy) && item != SecretItem::StorageProbe);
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
        if self.fault == "after-anchor" && item == SecretItem::VaultAnchorB {
            stop_child(76);
        }
        match fs::remove_file(self.path(item)) {
            Ok(()) => Ok(()),
            Err(e) if e.kind() == std::io::ErrorKind::NotFound => Ok(()),
            Err(_) => Err(ErrorCategory::StorageFailure),
        }
    }
}

fn vault(dir: &Path, fault: &str) -> Result<Vault, ErrorCategory> {
    Vault::new(
        dir.to_owned(),
        CheckedStorage::new(Arc::new(TestSlots {
            root: dir.to_owned(),
            fault: fault.to_owned(),
            on_open: None,
        })),
        Box::new(|| Ok(())),
    )
}

#[test]
fn only_a_clean_absolute_directory_is_accepted() -> TestResult {
    let dir = Directory::new()?;
    vault(&dir.0, "")?;
    for bad in [
        dir.0.join("..").join(dir.0.file_name().ok_or("no name")?),
        dir.0.join("../.."),
        PathBuf::from("/data/../etc"),
        PathBuf::from("vault"),
        PathBuf::from("./vault"),
        PathBuf::from("../vault"),
        PathBuf::new(),
    ] {
        assert!(
            matches!(vault(&bad, ""), Err(ErrorCategory::MalformedInput)),
            "{}",
            bad.display()
        );
    }
    Ok(())
}

#[test]
fn opens_and_rotates_real_ciphertexts_without_storing_the_seed_or_name() -> TestResult {
    let dir = Directory::new()?;
    let core = vault(&dir.0, "")?;
    assert_eq!(core.create()?.key_generation, 1);
    let label = "private name for rotation";
    assert_eq!(core.set_label(label)?.label, label);
    let seed = fs::read(dir.0.join("test-seed-a"))?;
    let old = fs::read(dir.0.join("test-key-a"))?;
    assert_eq!(core.rotate()?.key_generation, 2);
    assert!(!dir.0.join("test-key-a").try_exists()?);
    assert_ne!(fs::read(dir.0.join("test-key-b"))?, old);
    assert_database_omits(&dir.0, &[&seed, &old, label.as_bytes()])?;
    core.lock()?;
    assert!(matches!(core.verify_seed(), Err(ErrorCategory::Locked)));
    assert!(matches!(core.unlock(), Err(ErrorCategory::Locked)));
    let reopened = vault(&dir.0, "")?;
    assert_eq!(reopened.unlock()?.label, label);
    assert_eq!(reopened.verify_seed()?.key_generation, 2);
    assert_eq!(reopened.rotate()?.key_generation, 3);
    assert!(!dir.0.join("test-key-b").try_exists()?);
    Ok(())
}

fn assert_database_omits(dir: &Path, secrets: &[&[u8]]) -> TestResult {
    let db = fs::read(dir.join("vault.sqlite3"))?;
    for &secret in secrets {
        assert!(!db.windows(secret.len()).any(|w| w == secret));
    }
    Ok(())
}

#[test]
fn record_metadata_stays_in_the_encrypted_manifest() -> TestResult {
    let dir = Directory::new()?;
    let core = vault(&dir.0, "")?;
    core.create()?;
    let path = dir.0.join("vault.sqlite3");
    // Keep a reader open across the write to inspect a live WAL.
    let db = Connection::open(&path)?;
    assert_eq!(
        db.prepare("SELECT * FROM records")?
            .column_names()
            .collect::<Vec<_>>(),
        ["id", "sealed"]
    );
    assert_eq!(
        db.prepare("SELECT * FROM bootstrap")?
            .column_names()
            .collect::<Vec<_>>(),
        [
            "singleton",
            "id",
            "salt",
            "generation",
            "version",
            "nonce",
            "sealed"
        ]
    );
    let label = "metadata test label";
    core.set_label(label)?;
    core.lock()?;

    let mut stmt = db.prepare("SELECT sealed FROM records ORDER BY length(sealed)")?;
    let sealed = stmt
        .query_map([], |row| row.get::<_, Vec<u8>>(0))?
        .collect::<rusqlite::Result<Vec<_>>>()?;
    // Schema 1 has three empty arrays, a short CBOR string and a seed binding.
    // The only extra bytes in each row are the 16-byte authentication tag.
    let lengths: Vec<_> = sealed.iter().map(Vec::len).collect();
    assert_eq!(lengths, [17, 17, 17, 1 + label.len() + 16, 69 + 16]);
    let wal = fs::read(dir.0.join("vault.sqlite3-wal"))?;
    let updated = sealed.get(3).ok_or("missing encrypted label")?;
    assert!(wal.windows(updated.len()).any(|w| w == updated));
    let main = fs::read(&path)?;
    for data in [&main, &wal] {
        assert!(!data.windows(label.len()).any(|w| w == label.as_bytes()));
        for row in &sealed {
            let hash = pact_crypto::vault::digest(row);
            assert!(!data.windows(hash.len()).any(|w| w == hash));
        }
    }
    assert_eq!(vault(&dir.0, "")?.unlock()?.label, label);
    Ok(())
}

#[test]
fn replaced_seed_does_not_match_its_vault_binding() -> TestResult {
    let dir = Directory::new()?;
    let reopened = vault(&dir.0, "")?;
    reopened.create()?;
    fs::write(dir.0.join("test-seed-a"), [23; 32])?;
    assert!(matches!(
        reopened.verify_seed(),
        Err(ErrorCategory::InvalidEvidence)
    ));
    Ok(())
}

#[test]
fn interrupted_setup_and_both_sides_of_commit_recover() -> TestResult {
    let _exclusive = SPAWN.write().unwrap_or_else(PoisonError::into_inner);
    for (fault, code, generation) in [
        ("setup", 73, 1),
        ("before-commit", 71, 1),
        ("mid-transaction", 74, 1),
        ("after-commit", 72, 2),
        ("before-anchor", 75, 2),
        ("after-anchor", 76, 2),
    ] {
        let dir = Directory::unshared()?;
        if fault != "setup" {
            let core = vault(&dir.0, "")?;
            core.create()?;
            core.set_label("survives process death")?;
        }
        let status = Command::new(std::env::current_exe()?)
            .args(["--exact", "controller::tests::child_process"])
            .env("PACT_TEST_VAULT_DIR", &dir.0)
            .env("PACT_TEST_VAULT_FAULT", fault)
            .status()?;
        assert_eq!(status.code(), Some(code));
        let restarted = vault(&dir.0, "")?;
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
    let core = vault(Path::new(&dir), &fault)?;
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
    for update in [
        "UPDATE records SET sealed=zeroblob(length(sealed)) WHERE id=(SELECT min(id) FROM records)",
        "UPDATE bootstrap SET id=randomblob(32)",
        "UPDATE bootstrap SET salt=randomblob(32)",
        // Generation 3 selects the same slot as generation 1.
        "UPDATE bootstrap SET generation=x'0000000000000003'",
        "UPDATE bootstrap SET version=x'0000000000000002'",
        "UPDATE bootstrap SET nonce=randomblob(24)",
    ] {
        let dir = Directory::new()?;
        vault(&dir.0, "")?.create()?;
        fs::write(dir.0.join("test-key-b"), [17; 32])?;
        let path = dir.0.join("vault.sqlite3");
        let db = Connection::open(&path)?;
        assert_eq!(db.execute(update, [])?, 1);
        drop(db);
        assert!(vault(&dir.0, "")?.unlock().is_err(), "{update}");
        assert!(dir.0.join("test-key-a").try_exists()? && dir.0.join("test-key-b").try_exists()?);
        fs::remove_file(path)?;
        assert!(vault(&dir.0, "")?.create().is_err());
        assert!(dir.0.join("test-seed-a").try_exists()?);
    }
    Ok(())
}

fn rows(db: &Connection) -> rusqlite::Result<Vec<(Vec<u8>, Vec<u8>)>> {
    db.prepare("SELECT id, sealed FROM records ORDER BY id")?
        .query_map([], |row| Ok((row.get(0)?, row.get(1)?)))?
        .collect()
}

// The three tamper cases of docs/VAULT-AND-ARCHIVE.md, "Vault records". The
// third case, a full rollback to an older consistent snapshot, is not detected
// by local authentication; the specification states this limit.
#[test]
fn two_exchanged_rows_release_no_record() -> TestResult {
    let dir = Directory::new()?;
    vault(&dir.0, "")?.create()?;
    let db = Connection::open(dir.0.join("vault.sqlite3"))?;
    let rows = rows(&db)?;
    let [(first, a), (second, b), ..] = rows.as_slice() else {
        return Err("missing rows".into());
    };
    let swap = "UPDATE records SET sealed=?2 WHERE id=?1";
    assert_eq!(db.execute(swap, (first, b))?, 1);
    assert_eq!(db.execute(swap, (second, a))?, 1);
    drop(db);
    assert!(matches!(
        vault(&dir.0, "")?.unlock(),
        Err(ErrorCategory::InvalidEvidence)
    ));
    Ok(())
}

#[test]
fn an_older_row_under_the_current_manifest_is_unavailable() -> TestResult {
    let dir = Directory::new()?;
    let core = vault(&dir.0, "")?;
    core.create()?;
    let db = Connection::open(dir.0.join("vault.sqlite3"))?;
    let old = rows(&db)?;
    let label = "newer label";
    core.set_label(label)?;
    core.lock()?;
    // The label record is the only row that grows; it is now at version 2.
    let (id, stale) = old
        .into_iter()
        .zip(rows(&db)?)
        .find(|((_, before), (_, after))| after.len() == 1 + label.len() + 16 && before.len() == 17)
        .map(|(before, _)| before)
        .ok_or("missing label row")?;
    assert_eq!(
        db.execute("UPDATE records SET sealed=?2 WHERE id=?1", (&id, &stale))?,
        1
    );
    drop(db);
    assert!(matches!(
        vault(&dir.0, "")?.unlock(),
        Err(ErrorCategory::InvalidEvidence)
    ));
    Ok(())
}

#[expect(
    clippy::disallowed_methods,
    reason = "The recovery test must stop the child without running destructors."
)]
fn stop_child(code: i32) -> ! {
    std::process::exit(code)
}

#[test]
fn setup_inventory_does_not_open_an_orphan_seed() -> TestResult {
    let dir = Directory::new()?;
    let seed_path = dir.0.join("test-seed-a");
    fs::write(&seed_path, [7; 32])?;
    assert!(matches!(
        vault(&dir.0, "must-not-open")?.create(),
        Err(ErrorCategory::StorageFailure)
    ));
    assert!(seed_path.try_exists()?);
    Ok(())
}

/// Reports a slot as the Android adapter reports a Keystore key without its wrapped file:
/// presence checks and stores fail until the slot is deleted.
struct InterruptedSlots {
    slots: TestSlots,
    lost: Mutex<Vec<SecretItem>>,
    deleted: Mutex<Vec<SecretItem>>,
}
impl InterruptedSlots {
    fn is_lost(&self, item: SecretItem) -> ProviderResult<bool> {
        let lost = self
            .lost
            .lock()
            .map_err(|_| ErrorCategory::InternalFailure)?;
        Ok(lost.contains(&item))
    }
}
impl PlatformSecureStorage for InterruptedSlots {
    fn contains(&self, item: SecretItem) -> ProviderResult<bool> {
        if self.is_lost(item)? {
            return Err(ErrorCategory::StorageFailure);
        }
        self.slots.contains(item)
    }
    fn protect(
        &self,
        item: SecretItem,
        policy: AccessPolicy,
        secret: &SecretBytes,
    ) -> ProviderResult<ProtectionLevel> {
        if self.is_lost(item)? {
            return Err(ErrorCategory::StorageFailure);
        }
        self.slots.protect(item, policy, secret)
    }
    fn open(&self, item: SecretItem, policy: AccessPolicy) -> ProviderResult<Option<SecretBytes>> {
        self.slots.open(item, policy)
    }
    fn delete(&self, item: SecretItem) -> ProviderResult<()> {
        let failure = |_| ErrorCategory::InternalFailure;
        self.lost
            .lock()
            .map_err(failure)?
            .retain(|&lost| lost != item);
        // Each anchor write and check deletes anchor slots. The tests count the protected slots.
        if !matches!(item, SecretItem::VaultAnchorA | SecretItem::VaultAnchorB) {
            self.deleted.lock().map_err(failure)?.push(item);
        }
        self.slots.delete(item)
    }
}

/// The key generation of a created vault, or the refusal of setup.
type Created = Result<u64, ErrorCategory>;

/// Creates the vault with `lost` slots and returns the result and the deleted slots.
fn create_with_lost(
    dir: &Path,
    lost: &[SecretItem],
) -> Result<(Created, Vec<SecretItem>), Box<dyn Error>> {
    let slots = Arc::new(InterruptedSlots {
        slots: TestSlots {
            root: dir.to_owned(),
            fault: String::new(),
            on_open: None,
        },
        lost: Mutex::new(lost.to_vec()),
        deleted: Mutex::default(),
    });
    let storage: Arc<dyn PlatformSecureStorage> = slots.clone();
    let created = Vault::new(
        dir.to_owned(),
        CheckedStorage::new(storage),
        Box::new(|| Ok(())),
    )?
    .create();
    let deleted = slots.deleted.lock().map_err(|_| "poisoned")?.clone();
    Ok((created.map(|status| status.key_generation), deleted))
}

/// Stops a child process after it protects DEK A, so the staged database stays unpublished.
fn interrupt_setup(dir: &Path) -> TestResult {
    let status = Command::new(std::env::current_exe()?)
        .args(["--exact", "controller::tests::child_process"])
        .env("PACT_TEST_VAULT_DIR", dir)
        .env("PACT_TEST_VAULT_FAULT", "setup")
        .status()?;
    assert_eq!(status.code(), Some(73));
    assert!(dir.join("setup.sqlite3").try_exists()?);
    Ok(())
}

/// Unlocks a new controller of `dir` and checks the protected seed against its binding.
fn assert_vault_opens(dir: &Path) -> TestResult {
    let core = vault(dir, "")?;
    core.unlock()?;
    core.verify_seed()?;
    Ok(())
}

#[test]
fn setup_clears_an_interrupted_slot_write_of_its_staged_database() -> TestResult {
    use SecretItem::{RecipientSeedA, VaultDekA};
    let _exclusive = SPAWN.write().unwrap_or_else(PoisonError::into_inner);
    // The process stopped during the store of the seed: setup keeps DEK A and resumes.
    let dir = Directory::unshared()?;
    interrupt_setup(&dir.0)?;
    let dek = fs::read(dir.0.join("test-key-a"))?;
    let (created, deleted) = create_with_lost(&dir.0, &[RecipientSeedA])?;
    assert_eq!(created, Ok(1));
    assert_eq!(deleted, [RecipientSeedA]);
    assert_eq!(fs::read(dir.0.join("test-key-a"))?, dek);
    assert_vault_opens(&dir.0)?;

    // The process stopped during the store of the DEK, or after setup deleted a lost DEK:
    // no DEK opens the staged database. A seed in slot A can only be one of this setup.
    let cases: [(&[SecretItem], bool, &[SecretItem]); 3] = [
        (&[VaultDekA], false, &[VaultDekA]),
        (&[VaultDekA], true, &[VaultDekA, RecipientSeedA]),
        (&[], true, &[RecipientSeedA]),
    ];
    for (lost, seed, expected) in cases {
        let dir = Directory::unshared()?;
        interrupt_setup(&dir.0)?;
        fs::remove_file(dir.0.join("test-key-a"))?;
        if seed {
            fs::write(dir.0.join("test-seed-a"), [7; 32])?;
        }
        let (created, deleted) = create_with_lost(&dir.0, lost)?;
        assert_eq!(created, Ok(1));
        assert_eq!(deleted, expected);
        assert_vault_opens(&dir.0)?;
    }
    Ok(())
}

#[test]
fn setup_resumes_a_staged_database_without_a_deletion() -> TestResult {
    let _exclusive = SPAWN.write().unwrap_or_else(PoisonError::into_inner);
    let dir = Directory::unshared()?;
    interrupt_setup(&dir.0)?;
    let dek = fs::read(dir.0.join("test-key-a"))?;
    let (created, deleted) = create_with_lost(&dir.0, &[])?;
    assert_eq!(created, Ok(1));
    assert_eq!(deleted, []);
    assert_eq!(fs::read(dir.0.join("test-key-a"))?, dek);
    Ok(())
}

#[test]
fn a_b_slot_during_setup_refuses_before_a_deletion() -> TestResult {
    let _exclusive = SPAWN.write().unwrap_or_else(PoisonError::into_inner);
    let dir = Directory::unshared()?;
    interrupt_setup(&dir.0)?;
    fs::write(dir.0.join("test-key-b"), [17; 32])?;
    let (created, deleted) = create_with_lost(&dir.0, &[SecretItem::RecipientSeedA])?;
    assert_eq!(created, Err(ErrorCategory::StorageFailure));
    assert_eq!(deleted, []);
    assert!(dir.0.join("test-key-a").try_exists()? && dir.0.join("setup.sqlite3").try_exists()?);
    Ok(())
}

#[test]
fn a_slot_without_a_staged_database_is_a_loss_of_state() -> TestResult {
    for item in [SecretItem::VaultDekA, SecretItem::RecipientSeedA] {
        let dir = Directory::new()?;
        let (created, deleted) = create_with_lost(&dir.0, &[item])?;
        assert_eq!(created, Err(ErrorCategory::StorageFailure));
        assert_eq!(deleted, []);
        assert!(!dir.0.join("setup.sqlite3").try_exists()?);
    }
    // Healthy A slots of a vault whose live database is gone stay for a separate recovery.
    let dir = Directory::new()?;
    vault(&dir.0, "")?.create()?;
    fs::remove_file(dir.0.join("vault.sqlite3"))?;
    let (created, deleted) = create_with_lost(&dir.0, &[])?;
    assert_eq!(created, Err(ErrorCategory::StorageFailure));
    assert_eq!(deleted, []);
    assert!(dir.0.join("test-key-a").try_exists()? && dir.0.join("test-seed-a").try_exists()?);
    assert!(!dir.0.join("setup.sqlite3").try_exists()?);
    Ok(())
}

#[test]
fn a_lock_during_a_seed_prompt_rejects_its_result() -> TestResult {
    use std::sync::Barrier;
    let dir = Directory::new()?;
    vault(&dir.0, "")?.create()?;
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
        CheckedStorage::new(Arc::new(slots)),
        Box::new(|| Ok(())),
    )?);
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

/// Copies the live database and its WAL, as an attacker with write access to the sandbox can.
fn copy_database(from: &Path, to: &Path) -> TestResult {
    copy_database_as(from, to, "vault.sqlite3")
}

fn copy_database_as(from: &Path, to: &Path, target: &str) -> TestResult {
    for suffix in ["", "-wal", "-shm"] {
        let _absent = fs::remove_file(to.join(format!("{target}{suffix}")));
        let source = from.join(format!("vault.sqlite3{suffix}"));
        if source.try_exists()? {
            fs::copy(source, to.join(format!("{target}{suffix}")))?;
        }
    }
    Ok(())
}

#[test]
fn an_older_live_database_as_the_setup_database_is_rejected() -> TestResult {
    // One and two later commits put the newer anchor in the other slot and in the same slot.
    for (later, delete_anchors) in [(1, false), (2, false), (1, true)] {
        let dir = Directory::new()?;
        let saved = Directory::new()?;
        let core = vault(&dir.0, "")?;
        core.create()?;
        core.set_label("old")?;
        core.lock()?;
        copy_database(&dir.0, &saved.0)?;
        let core = vault(&dir.0, "")?;
        core.unlock()?;
        for _ in 0..later {
            core.set_label("new")?;
        }
        core.lock()?;
        for suffix in ["", "-wal", "-shm"] {
            let _absent = fs::remove_file(dir.0.join(format!("vault.sqlite3{suffix}")));
        }
        if delete_anchors {
            for name in ["test-anchor-a", "test-anchor-b"] {
                let _absent = fs::remove_file(dir.0.join(name));
            }
        }
        copy_database_as(&saved.0, &dir.0, "setup.sqlite3")?;
        assert!(dir.0.join("setup.sqlite3").try_exists()?);
        let anchors = [
            fs::read(dir.0.join("test-anchor-a")),
            fs::read(dir.0.join("test-anchor-b")),
        ];
        let expected = if delete_anchors {
            ErrorCategory::StorageFailure
        } else {
            ErrorCategory::InvalidEvidence
        };
        assert_eq!(
            vault(&dir.0, "")?.create().err(),
            Some(expected),
            "{later} {delete_anchors}"
        );
        assert!(!dir.0.join("vault.sqlite3").try_exists()?);
        let after = [
            fs::read(dir.0.join("test-anchor-a")),
            fs::read(dir.0.join("test-anchor-b")),
        ];
        assert_eq!(format!("{anchors:?}"), format!("{after:?}"));
    }
    Ok(())
}

#[test]
fn an_anchor_with_the_same_version_and_another_digest_is_rejected() -> TestResult {
    let dir = Directory::new()?;
    let core = vault(&dir.0, "")?;
    core.create()?;
    core.set_label("two")?;
    core.lock()?;
    let path = dir.0.join("test-anchor-b");
    let mut anchor = fs::read(&path)?;
    assert_eq!(anchor.get(..8), Some(&2_u64.to_be_bytes()[..]));
    if let Some(last) = anchor.last_mut() {
        *last ^= 1;
    }
    fs::write(&path, anchor)?;
    fs::write(dir.0.join("test-key-b"), [17; 32])?;
    assert!(matches!(
        vault(&dir.0, "")?.unlock(),
        Err(ErrorCategory::InvalidEvidence)
    ));
    assert!(dir.0.join("test-key-b").try_exists()?);
    Ok(())
}

#[test]
fn an_older_complete_database_is_rejected_without_slot_cleanup() -> TestResult {
    // One and two later commits put the newer anchor in the other slot and in the same slot.
    for later in 1..=2 {
        let dir = Directory::new()?;
        let saved = Directory::new()?;
        let core = vault(&dir.0, "")?;
        core.create()?;
        core.set_label("old")?;
        core.lock()?;
        copy_database(&dir.0, &saved.0)?;
        let core = vault(&dir.0, "")?;
        core.unlock()?;
        for _ in 0..later {
            core.set_label("new")?;
        }
        core.lock()?;
        let anchors = [
            fs::read(dir.0.join("test-anchor-a")),
            fs::read(dir.0.join("test-anchor-b")),
        ];
        fs::write(dir.0.join("test-key-b"), [17; 32])?;
        copy_database(&saved.0, &dir.0)?;
        assert!(
            matches!(
                vault(&dir.0, "")?.unlock(),
                Err(ErrorCategory::InvalidEvidence)
            ),
            "{later}"
        );
        assert!(dir.0.join("test-key-b").try_exists()?);
        let after = [
            fs::read(dir.0.join("test-anchor-a")),
            fs::read(dir.0.join("test-anchor-b")),
        ];
        assert_eq!(format!("{anchors:?}"), format!("{after:?}"));
    }
    Ok(())
}

#[test]
fn a_vault_without_its_anchor_does_not_open() -> TestResult {
    let dir = Directory::new()?;
    vault(&dir.0, "")?.create()?;
    for name in ["test-anchor-a", "test-anchor-b"] {
        let _absent = fs::remove_file(dir.0.join(name));
    }
    fs::write(dir.0.join("test-key-b"), [17; 32])?;
    assert!(matches!(
        vault(&dir.0, "")?.unlock(),
        Err(ErrorCategory::StorageFailure)
    ));
    assert!(dir.0.join("test-key-b").try_exists()?);
    Ok(())
}

#[test]
fn an_anchor_of_an_earlier_vault_is_replaced_at_setup() -> TestResult {
    let dir = Directory::new()?;
    fs::write(dir.0.join("test-anchor-a"), [5; 72])?;
    fs::write(dir.0.join("test-anchor-b"), [6; 72])?;
    let core = vault(&dir.0, "")?;
    core.create()?;
    core.set_label("fresh")?;
    core.lock()?;
    assert_eq!(vault(&dir.0, "")?.unlock()?.label, "fresh");
    Ok(())
}

#[test]
fn setup_rejects_an_unknown_staged_schema_before_it_opens_a_key() -> TestResult {
    use std::sync::Mutex;
    let dir = Directory::new()?;
    Connection::open(dir.0.join("setup.sqlite3"))?
        .execute_batch("PRAGMA journal_mode=WAL; CREATE TABLE unknown (x BLOB) STRICT")?;
    fs::write(dir.0.join("test-key-a"), [9; 32])?;
    let opened = Arc::new(Mutex::new(Vec::new()));
    let slots = TestSlots {
        root: dir.0.clone(),
        fault: String::new(),
        on_open: Some(Box::new({
            let opened = Arc::clone(&opened);
            move |item| opened.lock().unwrap().push(item)
        })),
    };
    let core = Vault::new(
        dir.0.clone(),
        CheckedStorage::new(Arc::new(slots)),
        Box::new(|| Ok(())),
    )?;
    assert!(matches!(core.create(), Err(ErrorCategory::InvalidEvidence)));
    assert!(!opened.lock().unwrap().contains(&SecretItem::VaultDekA));
    Ok(())
}
